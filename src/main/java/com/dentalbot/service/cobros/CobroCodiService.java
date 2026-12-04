package com.dentalbot.service.cobros;

import com.dentalbot.config.PeyProperties;
import com.dentalbot.domain.entity.CobroCodi;
import com.dentalbot.domain.entity.Transaccion;
import com.dentalbot.domain.enums.CanalCobro;
import com.dentalbot.domain.enums.EstadoCobro;
import com.dentalbot.domain.repository.CobroCodiRepository;
import com.dentalbot.domain.repository.TransaccionRepository;
import com.dentalbot.service.pey.PasarelaCodi;
import com.dentalbot.service.pey.PasarelaCodi.RespuestaPush;
import com.dentalbot.service.pey.PasarelaCodi.RespuestaQr;
import com.dentalbot.service.pey.PasarelaCodi.SolicitudCobro;
import com.dentalbot.service.pey.PeyApiException;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.time.Clock;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.EnumSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;

/**
 * Ciclo de vida de las solicitudes de cobro CoDi: borradores, envío (push al celular con QR de respaldo),
 * reenvío de cobros expirados, cobro de saldos (parcialidades) y expiración.
 */
@Service
public class CobroCodiService {

    private static final Logger log = LoggerFactory.getLogger(CobroCodiService.class);
    static final Set<EstadoCobro> RECUPERABLES = EnumSet.of(EstadoCobro.ENVIADO, EstadoCobro.EXPIRADO, EstadoCobro.FALLIDO);
    private static final int MAX_CONCEPTO = 40;

    private final CobroCodiRepository cobroRepository;
    private final TransaccionRepository transaccionRepository;
    private final PasarelaCodi pasarela;
    private final PeyProperties props;
    private final Clock clock;

    public CobroCodiService(CobroCodiRepository cobroRepository, TransaccionRepository transaccionRepository,
                            PasarelaCodi pasarela, PeyProperties props, Clock clockCobros) {
        this.cobroRepository = cobroRepository;
        this.transaccionRepository = transaccionRepository;
        this.pasarela = pasarela;
        this.props = props;
        this.clock = clockCobros;
    }

    /** Qué cobrar de una transacción recién pre-registrada. {@code monto} null = el monto completo. */
    public record SolicitudBorrador(Transaccion transaccion, String telefonoPaciente, BigDecimal monto) {}

    /** Resultado de un envío, para que el asistente arme el mensaje de WhatsApp. */
    public record ResultadoEnvio(CobroCodi cobro, boolean enviado, String qrPngBase64, String detalle) {}

    // =====================================================================================
    // Borradores (al pre-registrar) y envío (al pulsar "Cobrar")
    // =====================================================================================

    @Transactional
    public List<CobroCodi> crearBorradores(Long clinicaId, UUID loteId, String creadoPor,
                                           List<SolicitudBorrador> solicitudes) {
        List<CobroCodi> cobros = new ArrayList<>();
        for (SolicitudBorrador s : solicitudes) {
            Transaccion tx = s.transaccion();
            BigDecimal total = Dinero.escalar(tx.getMontoBruto());
            BigDecimal monto = s.monto() == null ? total : Dinero.escalar(s.monto()).min(total);
            if (monto.signum() <= 0) {
                continue;
            }
            CobroCodi c = nuevoCobro(clinicaId, tx, loteId, creadoPor, Dinero.telefono10(s.telefonoPaciente()), monto);
            c = cobroRepository.save(c);
            c.setNumRef(numRef(c));
            cobros.add(cobroRepository.save(c));
        }
        return cobros;
    }

    @Transactional
    public List<ResultadoEnvio> enviarBorradoresDelLote(UUID loteId, Long clinicaId) {
        List<ResultadoEnvio> resultados = new ArrayList<>();
        for (CobroCodi c : cobroRepository.findByLoteConfirmacionIdAndClinicaIdAndEstado(loteId, clinicaId,
            EstadoCobro.BORRADOR)) {
            resultados.add(enviar(c, null));
        }
        return resultados;
    }

    @Transactional
    public int cancelarBorradores(UUID loteId, Long clinicaId) {
        List<CobroCodi> borradores = cobroRepository.findByLoteConfirmacionIdAndClinicaIdAndEstado(loteId, clinicaId,
            EstadoCobro.BORRADOR);
        borradores.forEach(c -> c.setEstado(EstadoCobro.CANCELADO));
        cobroRepository.saveAll(borradores);
        return borradores.size();
    }

    /**
     * Envía el cobro. Con teléfono: push CoDi al celular; si Pey lo rechaza, cae a QR.
     * Sin teléfono (o {@code canalForzado == QR}): QR para que el doctor lo muestre en pantalla.
     */
    ResultadoEnvio enviar(CobroCodi c, CanalCobro canalForzado) {
        LocalDateTime ahora = LocalDateTime.now(clock);
        SolicitudCobro solicitud = new SolicitudCobro(c.getMonto(), c.getTelefonoPaciente(), c.getConcepto(),
            props.expiracionSegundos(), c.getNumRef(), metadata(c));
        c.setSimulado(pasarela.esSimulada());
        String detalleFallback = null;

        if (canalForzado != CanalCobro.QR && c.getTelefonoPaciente() != null) {
            try {
                RespuestaPush r = pasarela.solicitarCobroCelular(solicitud);
                c.setCanal(CanalCobro.PUSH_CELULAR);
                c.setPeyTransactionId(r.transactionId());
                c.setCodiId(r.codiId());
                marcarEnviado(c, ahora);
                return new ResultadoEnvio(cobroRepository.save(c), true, null, null);
            } catch (PeyApiException ex) {
                log.warn("Push CoDi rechazado para cobro {} ({}): {}. Se intenta QR.", c.getId(), ex.getTipo(),
                    ex.getMessage());
                detalleFallback = "No se pudo enviar al celular (" + ex.getTipo() + "), te mando el QR.";
            }
        }
        try {
            RespuestaQr r = pasarela.generarQr(solicitud);
            c.setCanal(CanalCobro.QR);
            c.setQrId(r.qrId());
            c.setQrString(r.qrString());
            marcarEnviado(c, ahora);
            return new ResultadoEnvio(cobroRepository.save(c), true, r.qrImagePngBase64(), detalleFallback);
        } catch (PeyApiException ex) {
            c.setEstado(EstadoCobro.FALLIDO);
            c.setErrorMensaje(recortar(ex.getTipo() + ": " + ex.getMessage(), 300));
            log.error("No se pudo generar el cobro {}: {} {}", c.getId(), ex.getTipo(), ex.getMessage());
            return new ResultadoEnvio(cobroRepository.save(c), false, null,
                "Pey rechazó el cobro (" + ex.getTipo() + ").");
        }
    }

    private void marcarEnviado(CobroCodi c, LocalDateTime ahora) {
        c.setEstado(EstadoCobro.ENVIADO);
        c.setEnviadoEn(ahora);
        c.setExpiraEn(ahora.plusSeconds(props.expiracionSegundos()));
        c.setErrorMensaje(null);
    }

    // =====================================================================================
    // Recuperación: reenviar cobros que no se pagaron
    // =====================================================================================

    /** Reenvía un cobro no pagado. El original queda REEMPLAZADO y el nuevo hereda monto, paciente y teléfono. */
    @Transactional
    public ResultadoEnvio reenviar(Long cobroId, Long clinicaId, CanalCobro canalForzado) {
        CobroCodi original = cobroRepository.findByIdAndClinicaId(cobroId, clinicaId)
            .orElseThrow(() -> new CobroNoDisponibleException("No encontré ese cobro."));
        if (original.getEstado() == EstadoCobro.PAGADO) {
            throw new CobroNoDisponibleException("Ese cobro ya está pagado ✅");
        }
        if (!RECUPERABLES.contains(original.getEstado())) {
            throw new CobroNoDisponibleException("Ese cobro ya no se puede reenviar (" + original.getEstado() + ").");
        }
        if (original.getIntento() >= props.maxIntentos()) {
            throw new CobroNoDisponibleException("Ya se intentó " + original.getIntento()
                + " veces. Cóbralo en mostrador o pide otro método de pago.");
        }
        original.setEstado(EstadoCobro.REEMPLAZADO);
        cobroRepository.save(original);

        CobroCodi nuevo = copiar(original);
        nuevo.setIntento(original.getIntento() + 1);
        nuevo.setCobroOrigenId(original.getId());
        nuevo = cobroRepository.save(nuevo);
        nuevo.setNumRef(numRef(nuevo));
        return enviar(nuevo, canalForzado);
    }

    /** "Reenvíale el cobro a Juan Pérez": toma el cobro pendiente más reciente de ese paciente. */
    @Transactional
    public ResultadoEnvio reenviarPorPaciente(Long clinicaId, String paciente) {
        CobroCodi c = cobroPendienteMasReciente(clinicaId, paciente)
            .orElseThrow(() -> new CobroNoDisponibleException("No encontré cobros pendientes de " + paciente + "."));
        return reenviar(c.getId(), clinicaId, null);
    }

    public Optional<CobroCodi> cobroPendienteMasReciente(Long clinicaId, String paciente) {
        return cobroRepository.findByClinicaIdAndEstadoIn(clinicaId, RECUPERABLES).stream()
            .filter(c -> Dinero.mismoNombre(paciente, c.getPaciente()))
            .max(Comparator.comparing(CobroCodi::getCreadoEn));
    }

    // =====================================================================================
    // Parcialidades: cobrar el saldo de un tratamiento
    // =====================================================================================

    /**
     * "Cóbrale el resto a Juan Pérez" o "cóbrale otros 1000 a Juan Pérez".
     * Busca el tratamiento del paciente con saldo y crea un cobro por {@code monto} (o por todo el saldo).
     */
    @Transactional
    public ResultadoEnvio cobrarSaldo(Long clinicaId, String paciente, BigDecimal monto, String telefono,
                                      String creadoPor) {
        Map<Long, List<CobroCodi>> porTransaccion = new LinkedHashMap<>();
        cobroRepository.findByClinicaIdAndEstadoIn(clinicaId,
                EnumSet.of(EstadoCobro.PAGADO, EstadoCobro.ENVIADO, EstadoCobro.EXPIRADO, EstadoCobro.FALLIDO,
                    EstadoCobro.REEMPLAZADO)).stream()
            .filter(c -> Dinero.mismoNombre(paciente, c.getPaciente()))
            .sorted(Comparator.comparing(CobroCodi::getCreadoEn).reversed())
            .forEach(c -> porTransaccion.computeIfAbsent(c.getTransaccionId(), k -> new ArrayList<>()).add(c));

        for (Map.Entry<Long, List<CobroCodi>> e : porTransaccion.entrySet()) {
            Transaccion tx = transaccionRepository.findById(e.getKey()).orElse(null);
            if (tx == null) {
                continue;
            }
            BigDecimal saldo = saldoPorCobrar(tx, e.getValue());
            if (saldo.signum() <= 0) {
                continue;
            }
            BigDecimal aCobrar = monto == null ? saldo : Dinero.escalar(monto).min(saldo);
            CobroCodi ultimo = e.getValue().get(0);
            String tel = telefono != null ? Dinero.telefono10(telefono) : ultimo.getTelefonoPaciente();
            CobroCodi nuevo = nuevoCobro(clinicaId, tx, ultimo.getLoteConfirmacionId(), creadoPor, tel, aCobrar);
            nuevo = cobroRepository.save(nuevo);
            nuevo.setNumRef(numRef(nuevo));
            return enviar(nuevo, null);
        }
        throw new CobroNoDisponibleException(paciente + " no tiene saldo pendiente por cobrar.");
    }

    /** Saldo = total del tratamiento − pagado − cobros enviados que siguen vigentes. */
    public static BigDecimal saldoPorCobrar(Transaccion tx, List<CobroCodi> cobros) {
        BigDecimal comprometido = Dinero.CERO;
        for (CobroCodi c : cobros) {
            if (c.getEstado() == EstadoCobro.PAGADO) {
                comprometido = comprometido.add(Dinero.escalar(c.getMontoPagado()));
            } else if (c.getEstado() == EstadoCobro.ENVIADO) {
                comprometido = comprometido.add(Dinero.escalar(c.getMonto()));
            }
        }
        return Dinero.escalar(tx.getMontoBruto()).subtract(comprometido).max(Dinero.CERO);
    }

    // =====================================================================================
    // Expiración
    // =====================================================================================

    /** Marca como EXPIRADO un cobro ENVIADO cuya vigencia ya pasó. Devuelve el cobro si cambió. */
    @Transactional
    public Optional<CobroCodi> expirarSiVencio(Long cobroId) {
        CobroCodi c = cobroRepository.findByIdParaActualizar(cobroId).orElse(null);
        LocalDateTime ahora = LocalDateTime.now(clock);
        if (c == null || c.getEstado() != EstadoCobro.ENVIADO || c.getExpiraEn() == null
            || c.getExpiraEn().isAfter(ahora)) {
            return Optional.empty();
        }
        c.setEstado(EstadoCobro.EXPIRADO);
        return Optional.of(cobroRepository.save(c));
    }

    // =====================================================================================
    // Helpers
    // =====================================================================================

    private CobroCodi nuevoCobro(Long clinicaId, Transaccion tx, UUID loteId, String creadoPor, String tel10,
                                 BigDecimal monto) {
        CobroCodi c = new CobroCodi();
        c.setClinicaId(clinicaId);
        c.setTransaccionId(tx.getId());
        c.setLoteConfirmacionId(loteId);
        c.setEspecialistaId(tx.getEspecialistaId());
        c.setPaciente(tx.getPacienteOProveedor());
        c.setConcepto(concepto(tx));
        c.setTelefonoPaciente(tel10);
        c.setCanal(tel10 != null ? CanalCobro.PUSH_CELULAR : CanalCobro.QR);
        c.setMonto(monto);
        c.setEstado(EstadoCobro.BORRADOR);
        c.setCreadoPorTelefono(creadoPor);
        c.setCreadoEn(LocalDateTime.now(clock));
        c.setNumRef(numRefTemporal(tx));
        return c;
    }

    private CobroCodi copiar(CobroCodi o) {
        CobroCodi c = new CobroCodi();
        c.setClinicaId(o.getClinicaId());
        c.setTransaccionId(o.getTransaccionId());
        c.setLoteConfirmacionId(o.getLoteConfirmacionId());
        c.setEspecialistaId(o.getEspecialistaId());
        c.setPaciente(o.getPaciente());
        c.setConcepto(o.getConcepto());
        c.setTelefonoPaciente(o.getTelefonoPaciente());
        c.setCanal(o.getCanal());
        c.setMonto(o.getMonto());
        c.setEstado(EstadoCobro.BORRADOR);
        c.setCreadoPorTelefono(o.getCreadoPorTelefono());
        c.setCreadoEn(LocalDateTime.now(clock));
        c.setNumRef(o.getNumRef());
        return c;
    }

    /** Pey: concept de máximo 40 caracteres. */
    static String concepto(Transaccion tx) {
        String base = tx.getCategoria() == null ? "Consulta dental" : tx.getCategoria();
        if (tx.getPacienteOProveedor() != null) {
            base = base + " - " + tx.getPacienteOProveedor();
        }
        return recortar(base, MAX_CONCEPTO);
    }

    /** Pey: numRef numérico de 1 a 7 dígitos. Se usa el id del cobro para conciliar. */
    static String numRef(CobroCodi c) {
        return String.valueOf(c.getId() == null ? 0 : c.getId() % 10_000_000L);
    }

    private static String numRefTemporal(Transaccion tx) {
        return String.valueOf(tx.getId() == null ? 0 : tx.getId() % 10_000_000L);
    }

    private static Map<String, String> metadata(CobroCodi c) {
        Map<String, String> m = new LinkedHashMap<>();
        if (c.getId() != null) {
            m.put("cobroId", String.valueOf(c.getId()));
        }
        m.put("clinicaId", String.valueOf(c.getClinicaId()));
        m.put("loteId", String.valueOf(c.getLoteConfirmacionId()));
        m.put("origen", "dentalbot");
        return m;
    }

    private static String recortar(String s, int max) {
        if (s == null) {
            return "";
        }
        return s.length() <= max ? s : s.substring(0, max);
    }

    /** Error de negocio con mensaje listo para mostrarse al doctor por WhatsApp. */
    public static class CobroNoDisponibleException extends RuntimeException {
        public CobroNoDisponibleException(String mensaje) {
            super(mensaje);
        }
    }
}
