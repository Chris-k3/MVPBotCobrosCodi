package com.dentalbot.service;

import com.dentalbot.domain.entity.Especialista;
import com.dentalbot.domain.entity.MensajeProcesado;
import com.dentalbot.domain.entity.UsuarioAutorizado;
import com.dentalbot.domain.repository.EspecialistaRepository;
import com.dentalbot.domain.repository.MensajeProcesadoRepository;
import com.dentalbot.domain.repository.UsuarioAutorizadoRepository;
import com.dentalbot.dto.finanzas.CorteCajaDTO;
import com.dentalbot.dto.finanzas.ResultadoPreRegistroDTO;
import com.dentalbot.dto.gemini.ExtraccionFinancieraDTO;
import com.dentalbot.dto.whatsapp.EventoWhatsAppDTO;
import com.dentalbot.dto.whatsapp.EventoWhatsAppDTO.TipoEvento;
import com.dentalbot.service.cobros.CobrosAsistenteService;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.scheduling.annotation.Async;
import org.springframework.stereotype.Service;

import java.time.LocalDateTime;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;

/**
 * Orquestador asíncrono del bot: parsea el webhook, valida usuario, garantiza idempotencia
 * por wamid y enruta el evento al flujo correspondiente.
 */
@Service
public class BotOrchestratorService {

    private static final Logger log = LoggerFactory.getLogger(BotOrchestratorService.class);

    static final String MENSAJE_CONTINGENCIA =
        "⚠️ No logré identificar montos claros en tu mensaje. ¿Podrías intentar de nuevo dictando el monto y el concepto?";
    private static final String PREFIJO_CONFIRMAR = "CONFIRM_";
    private static final String PREFIJO_CANCELAR = "CANCEL_";

    private final WebhookParserService webhookParserService;
    private final UsuarioAutorizadoRepository usuarioAutorizadoRepository;
    private final MensajeProcesadoRepository mensajeProcesadoRepository;
    private final EspecialistaRepository especialistaRepository;
    private final FinanzasDomainService finanzasDomainService;
    private final WhatsAppClientService whatsAppClientService;
    private final GeminiClientService geminiClientService;
    /** Asistente de cobros CoDi (puede ser null en pruebas antiguas: entonces se usa el flujo original). */
    private final CobrosAsistenteService cobrosAsistente;

    public BotOrchestratorService(WebhookParserService webhookParserService,
                                  UsuarioAutorizadoRepository usuarioAutorizadoRepository,
                                  MensajeProcesadoRepository mensajeProcesadoRepository,
                                  EspecialistaRepository especialistaRepository,
                                  FinanzasDomainService finanzasDomainService,
                                  WhatsAppClientService whatsAppClientService,
                                  GeminiClientService geminiClientService,
                                  CobrosAsistenteService cobrosAsistente) {
        this.webhookParserService = webhookParserService;
        this.usuarioAutorizadoRepository = usuarioAutorizadoRepository;
        this.mensajeProcesadoRepository = mensajeProcesadoRepository;
        this.especialistaRepository = especialistaRepository;
        this.finanzasDomainService = finanzasDomainService;
        this.whatsAppClientService = whatsAppClientService;
        this.geminiClientService = geminiClientService;
        this.cobrosAsistente = cobrosAsistente;
    }

    private boolean asistenteCobrosActivo() {
        return cobrosAsistente != null && cobrosAsistente.habilitado();
    }

    @Async("webhookExecutor")
    public void procesarPayloadWebhookAsync(Map<String, Object> rawPayload) {
        EventoWhatsAppDTO evento = null;
        UsuarioAutorizado usuario = null;
        try {
            // 1) Parseo
            Optional<EventoWhatsAppDTO> parsed = webhookParserService.parsearPayload(rawPayload);
            if (parsed.isEmpty() || parsed.get().tipoEvento() == TipoEvento.IGNORAR) {
                return;
            }
            evento = parsed.get();

            // 2) Usuario autorizado (antes de cualquier llamada externa)
            Optional<UsuarioAutorizado> usuarioOpt =
                usuarioAutorizadoRepository.findByTelefonoAndActivoTrue(evento.telefonoRemitente());
            if (usuarioOpt.isEmpty()) {
                log.warn("Mensaje {} bloqueado: teléfono no autorizado {}", evento.wamid(), evento.telefonoRemitente());
                return;
            }
            usuario = usuarioOpt.get();

            // 3) Idempotencia por wamid
            if (mensajeProcesadoRepository.existsById(evento.wamid())) {
                log.info("Mensaje {} duplicado; ignorado", evento.wamid());
                return;
            }
            mensajeProcesadoRepository.save(new MensajeProcesado(evento.wamid(), usuario.getClinicaId(), LocalDateTime.now()));

            // 4) Enrutamiento
            switch (evento.tipoEvento()) {
                case AUDIO, IMAGEN -> procesarMedia(evento, usuario);
                case BOTON_INTERACTIVO -> procesarBoton(evento, usuario);
                case TEXTO -> procesarTexto(evento, usuario);
                case IGNORAR -> log.debug("Evento ignorado");
            }
        } catch (Exception ex) {
            log.error("Error procesando webhook (wamid={}): {}",
                evento != null ? evento.wamid() : "n/a", ex.getMessage(), ex);
            enviarContingencia(evento, usuario);
        }
    }

    private void procesarMedia(EventoWhatsAppDTO evento, UsuarioAutorizado usuario) {
        byte[] bytes = whatsAppClientService.descargarMedia(evento.mediaId());
        if (asistenteCobrosActivo()) {
            cobrosAsistente.procesarMedia(evento, usuario, bytes);
            return;
        }
        List<String> nombres = especialistaRepository.findByClinicaIdAndActivoTrue(usuario.getClinicaId())
            .stream().map(Especialista::getNombre).toList();

        ExtraccionFinancieraDTO extraccion = geminiClientService.extraerMovimientos(bytes, evento.mimeType(), nombres);
        if (extraccion == null || extraccion.movimientos() == null || extraccion.movimientos().isEmpty()) {
            throw new IllegalStateException("Gemini no devolvió movimientos");
        }

        ResultadoPreRegistroDTO resultado =
            finanzasDomainService.crearLotePendiente(usuario.getClinicaId(), evento.telefonoRemitente(), extraccion);
        whatsAppClientService.enviarBotonesConfirmacion(evento.phoneNumberIdReceptor(), evento.telefonoRemitente(),
            resultado.mensajeResumenWhatsApp(), resultado.loteConfirmacionId());
    }

    private void procesarBoton(EventoWhatsAppDTO evento, UsuarioAutorizado usuario) {
        String payloadId = evento.botonPayloadId();
        if (payloadId == null) {
            return;
        }
        if (asistenteCobrosActivo() && cobrosAsistente.procesarBoton(evento, usuario)) {
            return;
        }
        boolean confirmar = payloadId.startsWith(PREFIJO_CONFIRMAR);
        boolean cancelar = payloadId.startsWith(PREFIJO_CANCELAR);
        if (!confirmar && !cancelar) {
            log.warn("Botón con payload desconocido: {}", payloadId);
            return;
        }
        UUID loteId = UUID.fromString(payloadId.substring((confirmar ? PREFIJO_CONFIRMAR : PREFIJO_CANCELAR).length()));

        if (cancelar && asistenteCobrosActivo()) {
            cobrosAsistente.alDescartarLote(payloadId, usuario.getClinicaId());
        }
        int afectadas = confirmar
            ? finanzasDomainService.confirmarLote(loteId, usuario.getClinicaId())
            : finanzasDomainService.descartarLote(loteId, usuario.getClinicaId());

        String mensaje;
        if (afectadas == 0) {
            mensaje = "ℹ️ Este registro ya fue procesado o no existe.";
        } else if (confirmar) {
            mensaje = "✅ Registro confirmado (" + afectadas + " movimiento(s)).";
        } else {
            mensaje = "🗑️ Registro descartado (" + afectadas + " movimiento(s)).";
        }
        whatsAppClientService.enviarTexto(evento.phoneNumberIdReceptor(), evento.telefonoRemitente(), mensaje);
    }

    private void procesarTexto(EventoWhatsAppDTO evento, UsuarioAutorizado usuario) {
        if (asistenteCobrosActivo()) {
            cobrosAsistente.procesarTexto(evento, usuario);
            return;
        }
        String texto = evento.textoMensaje() == null ? "" : evento.textoMensaje().trim().toLowerCase(Locale.ROOT);
        if (texto.equals("corte") || texto.equals("resumen") || texto.equals("caja")) {
            CorteCajaDTO corte = finanzasDomainService.calcularCorteDelDia(usuario.getClinicaId(), null);
            whatsAppClientService.enviarTexto(evento.phoneNumberIdReceptor(), evento.telefonoRemitente(),
                corte.reporteFormateadoWhatsApp());
        } else {
            List<String> nombres = especialistaRepository.findByClinicaIdAndActivoTrue(usuario.getClinicaId())
                .stream().map(Especialista::getNombre).toList();

            ExtraccionFinancieraDTO extraccion = geminiClientService.extraerMovimientosDesdeTexto(
                evento.textoMensaje(), nombres);

            if (extraccion == null || extraccion.movimientos() == null || extraccion.movimientos().isEmpty()) {
                throw new IllegalStateException("Gemini no devolvió movimientos desde el texto");
            }

            ResultadoPreRegistroDTO resultado =
                finanzasDomainService.crearLotePendiente(usuario.getClinicaId(), evento.telefonoRemitente(), extraccion);
            whatsAppClientService.enviarBotonesConfirmacion(evento.phoneNumberIdReceptor(), evento.telefonoRemitente(),
                resultado.mensajeResumenWhatsApp(), resultado.loteConfirmacionId());
        }
    }

    private void enviarContingencia(EventoWhatsAppDTO evento, UsuarioAutorizado usuario) {
        if (evento == null || usuario == null || evento.telefonoRemitente() == null) {
            return;
        }
        try {
            whatsAppClientService.enviarTexto(evento.phoneNumberIdReceptor(), evento.telefonoRemitente(), MENSAJE_CONTINGENCIA);
        } catch (Exception sendEx) {
            log.error("No se pudo enviar mensaje de contingencia: {}", sendEx.getMessage(), sendEx);
        }
    }
}
