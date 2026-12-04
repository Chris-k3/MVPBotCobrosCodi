package com.dentalbot.service.cobros;

import com.dentalbot.domain.entity.CobroCodi;
import com.dentalbot.domain.entity.Especialista;
import com.dentalbot.domain.entity.Transaccion;
import com.dentalbot.domain.entity.UsuarioAutorizado;
import com.dentalbot.domain.enums.CanalCobro;
import com.dentalbot.domain.enums.EstadoTransaccion;
import com.dentalbot.domain.enums.MetodoPago;
import com.dentalbot.domain.enums.TipoMovimiento;
import com.dentalbot.domain.repository.EspecialistaRepository;
import com.dentalbot.domain.repository.TransaccionRepository;
import com.dentalbot.dto.cobros.InterpretacionMensajeDTO;
import com.dentalbot.dto.cobros.InterpretacionMensajeDTO.Intencion;
import com.dentalbot.dto.cobros.InterpretacionMensajeDTO.ItemCobroDTO;
import com.dentalbot.dto.finanzas.ResultadoPreRegistroDTO;
import com.dentalbot.dto.whatsapp.EventoWhatsAppDTO;
import com.dentalbot.service.FinanzasDomainService;
import com.dentalbot.service.WhatsAppClientService;
import com.dentalbot.service.cobros.CobroCodiService.CobroNoDisponibleException;
import com.dentalbot.service.cobros.CobroCodiService.ResultadoEnvio;
import com.dentalbot.service.cobros.CobroCodiService.SolicitudBorrador;
import com.dentalbot.service.cobros.WhatsAppCobrosMessenger.Boton;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.UUID;

/**
 * Asistente de cobros por voz: decide qué hacer con cada mensaje del doctor.
 * <p>
 * Lo llama {@code BotOrchestratorService} después de sus filtros (usuario autorizado, idempotencia por wamid).
 * Flujo de cobro: nota de voz → Gemini → pre-registro (PENDIENTE) + borrador de cobro → botón "Cobrar por CoDi"
 * → push CoDi al celular del paciente (o QR) → webhook/consulta de respaldo → comisión y aviso al doctor.
 */
@Service
public class CobrosAsistenteService {

    private static final Logger log = LoggerFactory.getLogger(CobrosAsistenteService.class);

    public static final String PREFIJO_COBRAR = "COBRAR_";
    private static final String PREFIJO_CANCELAR = "CANCEL_";
    private static final Set<String> CMD_CORTE = Set.of("corte", "resumen", "caja", "corte de caja");
    private static final Set<String> CMD_COMISIONES = Set.of("comisiones", "comision", "comisión");
    private static final Set<String> CMD_PENDIENTES = Set.of("pendientes", "por cobrar", "quien no ha pagado",
        "quién no ha pagado");
    private static final Set<String> CMD_CUANTO = Set.of("cuanto llevo", "cuánto llevo", "cuanto llevo hoy",
        "cuánto llevo hoy", "como voy", "cómo voy");

    static final String AYUDA = """
        🤖 Puedo ayudarte con:
        • Cobrar: "Consulta finalizada de Juan Pérez, endodoncia de 2,500 con el Dr. Roberto, teléfono 4421234567"
        • Anticipos: "Ortodoncia de 5,000 a Ana López, hoy cóbrale 1,000"
        • Saldos: "Cóbrale el resto a Ana López"
        • Recuperar: "Reenvíale el cobro a Juan Pérez"
        • "corte", "comisiones", "pendientes" o "¿cuánto llevo hoy?\"""";

    private final GeminiIntencionService gemini;
    private final FinanzasDomainService finanzas;
    private final CobroCodiService cobroService;
    private final CorteCajaCodiService corteService;
    private final NotificadorCobrosService notificador;
    private final WhatsAppClientService whatsApp;
    private final WhatsAppCobrosMessenger messenger;
    private final EspecialistaRepository especialistaRepository;
    private final TransaccionRepository transaccionRepository;
    private final boolean habilitado;

    public CobrosAsistenteService(GeminiIntencionService gemini, FinanzasDomainService finanzas,
                                  CobroCodiService cobroService, CorteCajaCodiService corteService,
                                  NotificadorCobrosService notificador, WhatsAppClientService whatsApp,
                                  WhatsAppCobrosMessenger messenger, EspecialistaRepository especialistaRepository,
                                  TransaccionRepository transaccionRepository,
                                  @Value("${app.cobros.asistente-habilitado:true}") boolean habilitado) {
        this.gemini = gemini;
        this.finanzas = finanzas;
        this.cobroService = cobroService;
        this.corteService = corteService;
        this.notificador = notificador;
        this.whatsApp = whatsApp;
        this.messenger = messenger;
        this.especialistaRepository = especialistaRepository;
        this.transaccionRepository = transaccionRepository;
        this.habilitado = habilitado;
    }

    public boolean habilitado() {
        return habilitado;
    }

    // =====================================================================================
    // Entradas
    // =====================================================================================

    public void procesarTexto(EventoWhatsAppDTO e, UsuarioAutorizado u) {
        String t = normalizarComando(e.textoMensaje());
        Intencion rapida = CMD_CORTE.contains(t) ? Intencion.CORTE
            : CMD_COMISIONES.contains(t) ? Intencion.COMISIONES
            : CMD_PENDIENTES.contains(t) ? Intencion.PENDIENTES
            : CMD_CUANTO.contains(t) ? Intencion.CUANTO_LLEVO
            : t.equals("ayuda") || t.equals("menu") ? Intencion.DESCONOCIDA
            : null;
        if (rapida != null) {
            ejecutar(rapida, new InterpretacionMensajeDTO(rapida.name(), null, null, null, List.of()), e, u);
            return;
        }
        ejecutar(null, gemini.interpretarTexto(e.textoMensaje(), nombresEspecialistas(u.getClinicaId())), e, u);
    }

    public void procesarMedia(EventoWhatsAppDTO e, UsuarioAutorizado u, byte[] bytes) {
        ejecutar(null, gemini.interpretarMedia(bytes, e.mimeType(), nombresEspecialistas(u.getClinicaId())), e, u);
    }

    /** @return true si el botón pertenece al flujo de cobros y ya se atendió. */
    public boolean procesarBoton(EventoWhatsAppDTO e, UsuarioAutorizado u) {
        String id = e.botonPayloadId();
        if (id == null) {
            return false;
        }
        try {
            if (id.startsWith(PREFIJO_COBRAR)) {
                cobrarLote(UUID.fromString(id.substring(PREFIJO_COBRAR.length())), e, u);
                return true;
            }
            if (id.startsWith(NotificadorCobrosService.PREFIJO_REENVIAR)) {
                Long cobroId = Long.parseLong(id.substring(NotificadorCobrosService.PREFIJO_REENVIAR.length()));
                responderEnvio(e, cobroService.reenviar(cobroId, u.getClinicaId(), null));
                return true;
            }
            if (id.startsWith(NotificadorCobrosService.PREFIJO_QR)) {
                Long cobroId = Long.parseLong(id.substring(NotificadorCobrosService.PREFIJO_QR.length()));
                responderEnvio(e, cobroService.reenviar(cobroId, u.getClinicaId(), CanalCobro.QR));
                return true;
            }
        } catch (CobroNoDisponibleException ex) {
            responder(e, "ℹ️ " + ex.getMessage());
            return true;
        }
        return false;
    }

    /** Al descartar un lote (botón CANCEL_), también se cancelan sus cobros en borrador. */
    public void alDescartarLote(String botonPayloadId, Long clinicaId) {
        if (botonPayloadId != null && botonPayloadId.startsWith(PREFIJO_CANCELAR)) {
            try {
                cobroService.cancelarBorradores(UUID.fromString(botonPayloadId.substring(PREFIJO_CANCELAR.length())),
                    clinicaId);
            } catch (IllegalArgumentException ignorada) {
                // payload malformado: lo maneja el orquestador
            }
        }
    }

    // =====================================================================================
    // Ruteo por intención
    // =====================================================================================

    private void ejecutar(Intencion forzada, InterpretacionMensajeDTO i, EventoWhatsAppDTO e, UsuarioAutorizado u) {
        Intencion intencion = forzada != null ? forzada : i.intencionEnum();
        Long clinica = u.getClinicaId();
        log.info("Intención detectada: {} (wamid={})", intencion, e.wamid());
        try {
            switch (intencion) {
                case COBRAR -> preRegistrarCobro(i, e, u);
                case REGISTRAR -> preRegistrarMovimientos(i, e, u);
                case COBRAR_SALDO -> responderEnvio(e, cobroService.cobrarSaldo(clinica, requerirPaciente(i),
                    i.monto(), i.telefonoPaciente(), e.telefonoRemitente()));
                case REENVIAR -> responderEnvio(e, cobroService.reenviarPorPaciente(clinica, requerirPaciente(i)));
                case CORTE -> responder(e, corteService.calcular(clinica, null).reporteFormateadoWhatsApp());
                case COMISIONES -> responder(e, corteService.mensajeComisiones(clinica));
                case PENDIENTES -> responder(e, corteService.mensajePendientes(clinica));
                case CUANTO_LLEVO -> responder(e, corteService.mensajeCuantoLlevo(clinica, e.telefonoRemitente()));
                case DESCONOCIDA -> responder(e, AYUDA);
            }
        } catch (CobroNoDisponibleException ex) {
            responder(e, "ℹ️ " + ex.getMessage());
        }
    }

    /** COBRAR: pre-registro con método CODI + borradores de cobro + botón "Cobrar por CoDi". */
    private void preRegistrarCobro(InterpretacionMensajeDTO i, EventoWhatsAppDTO e, UsuarioAutorizado u) {
        if (i.movimientosSeguros().isEmpty()) {
            throw new IllegalStateException("Gemini no devolvió movimientos para cobrar");
        }
        Long clinica = u.getClinicaId();
        ResultadoPreRegistroDTO pre = finanzas.crearLotePendiente(clinica, e.telefonoRemitente(),
            i.comoExtraccion(MetodoPago.CODI));

        List<Transaccion> txs = new ArrayList<>(transaccionRepository.findByLoteConfirmacionIdAndClinicaIdAndEstado(
            pre.loteConfirmacionId(), clinica, EstadoTransaccion.PENDIENTE));
        List<SolicitudBorrador> solicitudes = emparejar(txs, i.movimientosSeguros());
        List<CobroCodi> borradores = cobroService.crearBorradores(clinica,
            pre.loteConfirmacionId(), e.telefonoRemitente(), solicitudes);

        StringBuilder cuerpo = new StringBuilder(pre.mensajeResumenWhatsApp().replace("¿Confirmas el registro?", "").trim());
        cuerpo.append("\n\n📲 *Cobro CoDi*");
        for (CobroCodi c : borradores) {
            cuerpo.append("\n• ").append(c.getPaciente() == null ? "Paciente" : c.getPaciente()).append(": ")
                .append(Dinero.moneda(c.getMonto()))
                .append(c.getTelefonoPaciente() != null ? " al celular …" + c.getTelefonoPaciente().substring(6)
                    : " con QR (no me diste teléfono)");
        }
        cuerpo.append("\n\n¿Lo cobro?");
        messenger.botones(e.phoneNumberIdReceptor(), e.telefonoRemitente(), cuerpo.toString(), List.of(
            new Boton(PREFIJO_COBRAR + pre.loteConfirmacionId(), "💸 Cobrar por CoDi"),
            new Boton(PREFIJO_CANCELAR + pre.loteConfirmacionId(), "🗑️ Descartar")));
    }

    /** REGISTRAR: el flujo original (movimientos ya pagados), sin cambios. */
    private void preRegistrarMovimientos(InterpretacionMensajeDTO i, EventoWhatsAppDTO e, UsuarioAutorizado u) {
        if (i.movimientosSeguros().isEmpty()) {
            throw new IllegalStateException("Gemini no devolvió movimientos para registrar");
        }
        ResultadoPreRegistroDTO pre = finanzas.crearLotePendiente(u.getClinicaId(), e.telefonoRemitente(),
            i.comoExtraccion(null));
        whatsApp.enviarBotonesConfirmacion(e.phoneNumberIdReceptor(), e.telefonoRemitente(),
            pre.mensajeResumenWhatsApp(), pre.loteConfirmacionId());
    }

    private void cobrarLote(UUID lote, EventoWhatsAppDTO e, UsuarioAutorizado u) {
        int confirmadas = finanzas.confirmarLote(lote, u.getClinicaId());
        List<ResultadoEnvio> envios = cobroService.enviarBorradoresDelLote(lote, u.getClinicaId());
        if (confirmadas == 0 && envios.isEmpty()) {
            responder(e, "ℹ️ Este cobro ya fue procesado o no existe.");
            return;
        }
        envios.forEach(r -> responderEnvio(e, r));
    }

    /** Asocia cada transacción CODI recién creada con el movimiento que la originó (teléfono y anticipo). */
    static List<SolicitudBorrador> emparejar(List<Transaccion> txs, List<ItemCobroDTO> items) {
        List<ItemCobroDTO> libres = new ArrayList<>(items);
        List<SolicitudBorrador> r = new ArrayList<>();
        for (Transaccion tx : txs) {
            if (tx.getTipo() != TipoMovimiento.INGRESO || tx.getMetodoPago() != MetodoPago.CODI) {
                continue;
            }
            ItemCobroDTO item = libres.stream()
                .filter(it -> it.tipo() == TipoMovimiento.INGRESO && it.montoBruto() != null
                    && Dinero.escalar(it.montoBruto()).compareTo(Dinero.escalar(tx.getMontoBruto())) == 0
                    && (tx.getPacienteOProveedor() == null
                        || Dinero.mismoNombre(it.pacienteOProveedor(), tx.getPacienteOProveedor())))
                .findFirst().orElse(null);
            if (item != null) {
                libres.remove(item);
            }
            r.add(new SolicitudBorrador(tx, item == null ? null : item.telefonoPaciente(),
                item == null ? null : item.montoACobrar()));
        }
        return r;
    }

    // =====================================================================================

    private void responderEnvio(EventoWhatsAppDTO e, ResultadoEnvio r) {
        notificador.notificarEnvio(e.phoneNumberIdReceptor(), e.telefonoRemitente(), r);
    }

    private void responder(EventoWhatsAppDTO e, String texto) {
        whatsApp.enviarTexto(e.phoneNumberIdReceptor(), e.telefonoRemitente(), texto);
    }

    private static String requerirPaciente(InterpretacionMensajeDTO i) {
        if (i.paciente() == null || i.paciente().isBlank()) {
            throw new CobroNoDisponibleException("¿A qué paciente? Dime su nombre, por ejemplo: \"reenvíale el cobro a Juan Pérez\".");
        }
        return i.paciente();
    }

    private List<String> nombresEspecialistas(Long clinicaId) {
        return especialistaRepository.findByClinicaIdAndActivoTrue(clinicaId).stream().map(Especialista::getNombre).toList();
    }

    static String normalizarComando(String texto) {
        if (texto == null) {
            return "";
        }
        return texto.trim().toLowerCase(Locale.ROOT).replaceAll("[¿?¡!.]", "").replaceAll("\\s+", " ").trim();
    }
}
