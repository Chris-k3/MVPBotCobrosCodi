package com.dentalbot.service.cobros;

import com.dentalbot.config.PeyProperties;
import com.dentalbot.domain.entity.CobroCodi;
import com.dentalbot.domain.entity.WebhookPeyProcesado;
import com.dentalbot.domain.enums.EstadoCobro;
import com.dentalbot.domain.repository.CobroCodiRepository;
import com.dentalbot.domain.repository.WebhookPeyProcesadoRepository;
import com.dentalbot.service.cobros.PagoCodiService.PagoRegistrado;
import com.dentalbot.service.pey.PasarelaCodi;
import com.dentalbot.service.pey.PasarelaCodi.EstadoPago;
import com.dentalbot.service.pey.StandardWebhookVerifier;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;

import java.math.BigDecimal;
import java.time.Clock;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Optional;

/**
 * Conciliación de pagos CoDi. Tres entradas, una sola lógica:
 * <ol>
 *   <li>Webhook firmado de Pey ({@link #procesarWebhook}).</li>
 *   <li>Consulta de respaldo cada minuto con GET /transaction/{id} ({@link #revisarCobrosVigentes}),
 *       por si un webhook se pierde.</li>
 *   <li>Pago simulado en modo demo ({@link #confirmarPago}).</li>
 * </ol>
 * La conciliación es por ID: {@code metadata.externalMetadata.cobroId} (lo que enviamos al crear el cobro),
 * el transactionId de Pey (push) o el codiQrId (QR).
 */
@Service
public class ConciliacionCodiService {

    private static final Logger log = LoggerFactory.getLogger(ConciliacionCodiService.class);

    public enum ResultadoWebhook { PROCESADO, DUPLICADO, FIRMA_INVALIDA, IGNORADO }

    private final PagoCodiService pagoService;
    private final CobroCodiService cobroService;
    private final NotificadorCobrosService notificador;
    private final CobroCodiRepository cobroRepository;
    private final WebhookPeyProcesadoRepository webhookRepository;
    private final PasarelaCodi pasarela;
    private final PeyProperties props;
    private final ObjectMapper objectMapper;
    private final Clock clock;
    private final StandardWebhookVerifier verificador;

    public ConciliacionCodiService(PagoCodiService pagoService, CobroCodiService cobroService,
                                   NotificadorCobrosService notificador, CobroCodiRepository cobroRepository,
                                   WebhookPeyProcesadoRepository webhookRepository, PasarelaCodi pasarela,
                                   PeyProperties props, ObjectMapper objectMapper, Clock clockCobros) {
        this.pagoService = pagoService;
        this.cobroService = cobroService;
        this.notificador = notificador;
        this.cobroRepository = cobroRepository;
        this.webhookRepository = webhookRepository;
        this.pasarela = pasarela;
        this.props = props;
        this.objectMapper = objectMapper;
        this.clock = clockCobros;
        this.verificador = props.webhookSecret() == null || props.webhookSecret().isBlank()
            ? null : new StandardWebhookVerifier(props.webhookSecret(), clockCobros);
    }

    /** Registra el pago (idempotente) y avisa al doctor y a la clínica. */
    public Optional<PagoRegistrado> confirmarPago(Long cobroId, BigDecimal monto, String peyTransactionId) {
        Optional<PagoRegistrado> pago = pagoService.registrarPago(cobroId, monto, peyTransactionId);
        pago.ifPresent(notificador::notificarPago);
        return pago;
    }

    // =====================================================================================
    // Webhook de Pey
    // =====================================================================================

    public ResultadoWebhook procesarWebhook(String webhookId, String timestamp, String firma, String body) {
        if (verificador == null) {
            if (!props.simulado()) {
                log.error("Webhook de Pey rechazado: falta app.pey.webhook-secret en modo REAL");
                return ResultadoWebhook.FIRMA_INVALIDA;
            }
            log.warn("[SIMULADO] Webhook de Pey sin verificación de firma (no hay secreto configurado)");
        } else if (!verificador.esValida(webhookId, timestamp, firma, body)) {
            log.warn("Webhook de Pey con firma inválida (webhook-id={})", webhookId);
            return ResultadoWebhook.FIRMA_INVALIDA;
        }

        if (webhookId != null) {
            if (webhookRepository.existsById(webhookId)) {
                return ResultadoWebhook.DUPLICADO;
            }
            webhookRepository.save(new WebhookPeyProcesado(webhookId, LocalDateTime.now(clock)));
        }

        log.info("Webhook de Pey recibido (webhook-id={}): {}", webhookId, body);
        JsonNode raiz;
        try {
            raiz = objectMapper.readTree(body);
        } catch (Exception ex) {
            log.warn("Webhook de Pey con JSON inválido: {}", ex.getMessage());
            return ResultadoWebhook.IGNORADO;
        }
        EventoPago evento = EventoPago.desde(raiz);
        Optional<CobroCodi> cobro = resolverCobro(evento);
        if (cobro.isEmpty()) {
            log.info("Webhook de Pey sin cobro asociado (tipo={}, tx={})", evento.tipo(), evento.transactionId());
            return ResultadoWebhook.IGNORADO;
        }

        boolean pagado = evento.indicaPago();
        BigDecimal monto = evento.monto();
        // Fuente de verdad: si tenemos transactionId, confirmamos contra la API en lugar de confiar en el payload.
        if (evento.transactionId() != null && !pasarela.esSimulada()) {
            try {
                EstadoPago estado = pasarela.consultarTransaccion(evento.transactionId());
                pagado = estado.pagado();
                monto = estado.monto() != null ? estado.monto() : monto;
            } catch (Exception ex) {
                log.warn("No se pudo confirmar {} contra la API; se usa el payload firmado: {}",
                    evento.transactionId(), ex.getMessage());
            }
        }
        if (!pagado) {
            log.info("Evento de Pey para cobro {} sin pago confirmado (tipo={}, status={})", cobro.get().getId(),
                evento.tipo(), evento.status());
            return ResultadoWebhook.IGNORADO;
        }
        confirmarPago(cobro.get().getId(), monto, evento.transactionId());
        return ResultadoWebhook.PROCESADO;
    }

    /** Orden: metadata.externalMetadata.cobroId (lo que enviamos), transactionId (push) y codiQrId (QR). */
    private Optional<CobroCodi> resolverCobro(EventoPago e) {
        if (e.cobroId() != null) {
            Optional<CobroCodi> porMetadata = cobroRepository.findById(e.cobroId());
            if (porMetadata.isPresent()) {
                return porMetadata;
            }
        }
        if (e.transactionId() != null) {
            Optional<CobroCodi> porTx = cobroRepository.findByPeyTransactionId(e.transactionId());
            if (porTx.isPresent()) {
                return porTx;
            }
        }
        if (e.codiQrId() != null) {
            return cobroRepository.findFirstByQrIdOrderByIdDesc(e.codiQrId());
        }
        return Optional.empty();
    }

    /**
     * Evento de Pey (https://docs.pey.mx/docs/webhooks/codi/qr/ y /codi/pn/). Cuerpo plano:
     * <pre>
     * {"type": "codi.qr.payment_received" | "codi.pn.payment_received",
     *  "amount": 150, "apiKeyId": "...", "codiQrId": "..." (solo QR), "concept": "...", "datePaid": 1790724818,
     *  "numRef": "12345", "transactionId": "01H...", "bankAccountId": "..." (si se envió),
     *  "metadata": {"clabe", "bankCode", "trackingKey", ..., "externalMetadata": {lo que mandamos al crear}}}
     * </pre>
     * También acepta la envoltura {"type", "data": {...}} de Standard Webhooks por si Pey la adopta.
     */
    record EventoPago(String tipo, String status, String transactionId, String codiQrId, Long cobroId,
                      BigDecimal monto) {

        static final String QR_PAGADO = "codi.qr.payment_received";
        static final String PN_PAGADO = "codi.pn.payment_received";

        static EventoPago desde(JsonNode raiz) {
            JsonNode d = raiz.path("data").isObject() ? raiz.path("data") : raiz;
            String tipo = primero(texto(raiz, "type"), texto(d, "type"));
            String status = texto(d, "status");
            String tx = texto(d, "transactionId");
            String qr = texto(d, "codiQrId");
            JsonNode meta = d.path("metadata");
            String cobro = primero(texto(meta.path("externalMetadata"), "cobroId"), texto(meta, "cobroId"));
            Long cobroId = null;
            if (cobro != null) {
                try {
                    cobroId = Long.parseLong(cobro.trim());
                } catch (NumberFormatException ignorada) {
                    // metadata ajena
                }
            }
            BigDecimal monto = d.path("amount").isNumber() ? d.get("amount").decimalValue() : null;
            return new EventoPago(tipo, status, tx, qr, cobroId, monto);
        }

        boolean indicaPago() {
            if (status != null && status.equalsIgnoreCase("PAID")) {
                return true;
            }
            return QR_PAGADO.equals(tipo) || PN_PAGADO.equals(tipo);
        }

        private static String texto(JsonNode n, String campo) {
            return n != null && n.hasNonNull(campo) ? n.get(campo).asText() : null;
        }

        private static String primero(String... valores) {
            for (String v : valores) {
                if (v != null && !v.isBlank()) {
                    return v;
                }
            }
            return null;
        }
    }

    // =====================================================================================
    // Consulta de respaldo + expiración (llamado por CobroCodiScheduler)
    // =====================================================================================

    public void revisarCobrosVigentes() {
        for (CobroCodi c : cobroRepository.findByEstado(EstadoCobro.ENVIADO)) {
            try {
                if (c.getPeyTransactionId() != null) {
                    EstadoPago estado = pasarela.consultarTransaccion(c.getPeyTransactionId());
                    if (estado.pagado()) {
                        log.info("Consulta de respaldo: cobro {} pagado", c.getId());
                        confirmarPago(c.getId(), estado.monto(), c.getPeyTransactionId());
                        continue;
                    }
                } else if (c.getQrId() != null) {
                    // Un QR puede pagarse más de una vez; para el cobro basta el primer pago.
                    List<EstadoPago> pagos = pasarela.consultarPagosQr(c.getQrId());
                    if (!pagos.isEmpty()) {
                        EstadoPago p = pagos.get(0);
                        log.info("Consulta de respaldo: QR del cobro {} pagado (tx={})", c.getId(), p.transactionId());
                        confirmarPago(c.getId(), p.monto(), p.transactionId());
                        continue;
                    }
                }
                cobroService.expirarSiVencio(c.getId()).ifPresent(notificador::notificarExpirado);
            } catch (Exception ex) {
                log.error("Error revisando cobro {}: {}", c.getId(), ex.getMessage(), ex);
            }
        }
    }
}
