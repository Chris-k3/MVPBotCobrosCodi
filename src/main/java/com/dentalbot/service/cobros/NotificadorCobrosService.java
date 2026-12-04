package com.dentalbot.service.cobros;

import com.dentalbot.domain.entity.CobroCodi;
import com.dentalbot.domain.entity.Especialista;
import com.dentalbot.domain.repository.EspecialistaRepository;
import com.dentalbot.service.cobros.CobroCodiService.ResultadoEnvio;
import com.dentalbot.service.cobros.PagoCodiService.PagoRegistrado;
import com.dentalbot.service.cobros.WhatsAppCobrosMessenger.Boton;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;

import java.math.BigDecimal;
import java.util.List;
import java.util.Optional;

/**
 * Mensajes de WhatsApp del flujo de cobros. Nunca lanza excepciones: un aviso que falla no debe
 * deshacer un pago ya registrado.
 * <p>
 * Nota: WhatsApp solo permite mensajes libres a quien escribió al bot en las últimas 24 h. Para que el doctor
 * reciba su comisión, debe haberle escrito al bot ese día (o usar una plantilla aprobada).
 */
@Service
public class NotificadorCobrosService {

    private static final Logger log = LoggerFactory.getLogger(NotificadorCobrosService.class);

    public static final String PREFIJO_REENVIAR = "REENVIAR_";
    public static final String PREFIJO_QR = "QR_";

    private final WhatsAppCobrosMessenger messenger;
    private final EspecialistaRepository especialistaRepository;
    private final CorteCajaCodiService corteService;

    public NotificadorCobrosService(WhatsAppCobrosMessenger messenger, EspecialistaRepository especialistaRepository,
                                    CorteCajaCodiService corteService) {
        this.messenger = messenger;
        this.especialistaRepository = especialistaRepository;
        this.corteService = corteService;
    }

    /** Diferenciador 1: al llegar el pago, el doctor recibe su comisión y la clínica la confirmación. */
    public void notificarPago(PagoRegistrado pago) {
        CobroCodi c = pago.cobro();
        Optional<Especialista> doctor = Optional.ofNullable(c.getEspecialistaId())
            .flatMap(especialistaRepository::findById);
        String sim = Boolean.TRUE.equals(c.getSimulado()) ? " _(simulado)_" : "";
        String paciente = c.getPaciente() == null ? "El paciente" : c.getPaciente();
        String saldo = pago.liquidado() ? "" : "\nSaldo pendiente del tratamiento: " + Dinero.moneda(pago.saldoRestante());

        String telDoctor = doctor.map(Especialista::getTelefono).filter(t -> !t.isBlank()).orElse(null);
        if (telDoctor != null) {
            BigDecimal llevaHoy = corteService.comisionDelDia(c.getClinicaId(), doctor.get().getId());
            enviarSeguro(() -> messenger.textoDesdeClinica(c.getClinicaId(), telDoctor,
                "💰 " + paciente + " pagó " + Dinero.moneda(c.getMontoPagado()) + " de " + c.getConcepto()
                    + " por CoDi" + sim + ".\nTu comisión: *" + Dinero.moneda(pago.comisionDevengada()) + "*"
                    + "\nLlevas hoy: " + Dinero.moneda(llevaHoy) + saldo));
        }

        boolean mismoNumero = telDoctor != null && Dinero.telefono10(telDoctor) != null
            && Dinero.telefono10(telDoctor).equals(Dinero.telefono10(c.getCreadoPorTelefono()));
        if (!mismoNumero) {
            String comision = doctor.map(d -> "\nComisión " + d.getNombre() + ": " + Dinero.moneda(pago.comisionDevengada()))
                .orElse("");
            enviarSeguro(() -> messenger.textoDesdeClinica(c.getClinicaId(), c.getCreadoPorTelefono(),
                "✅ Cobro recibido" + sim + "\n" + paciente + " · " + Dinero.moneda(c.getMontoPagado()) + " por CoDi"
                    + comision + saldo + "\nEscribe \"corte\" para ver la caja del día."));
        }
    }

    /** Diferenciador 3: el cobro expiró sin pago; se ofrece reenviar o mostrar QR. */
    public void notificarExpirado(CobroCodi c) {
        String paciente = c.getPaciente() == null ? "El paciente" : c.getPaciente();
        String cuerpo = "⏰ " + paciente + " no ha pagado " + Dinero.moneda(c.getMonto()) + " (" + c.getConcepto() + ")."
            + "\nLa solicitud CoDi expiró. ¿Qué hacemos?";
        enviarSeguro(() -> messenger.botonesDesdeClinica(c.getClinicaId(), c.getCreadoPorTelefono(), cuerpo, List.of(
            new Boton(PREFIJO_REENVIAR + c.getId(), "🔁 Reenviar cobro"),
            new Boton(PREFIJO_QR + c.getId(), "📷 Mostrar QR"))));
    }

    /** Mensaje al doctor tras enviar un cobro (push o QR). */
    public void notificarEnvio(String phoneNumberId, String destino, ResultadoEnvio r) {
        CobroCodi c = r.cobro();
        String sim = Boolean.TRUE.equals(c.getSimulado()) ? " _(simulado)_" : "";
        String paciente = c.getPaciente() == null ? "el paciente" : c.getPaciente();
        if (!r.enviado()) {
            enviarSeguro(() -> messenger.texto(phoneNumberId, destino, "⚠️ No pude generar el cobro de " + paciente
                + " por " + Dinero.moneda(c.getMonto()) + ". " + (r.detalle() == null ? "" : r.detalle())
                + "\nIntenta de nuevo con \"reenvíale el cobro a " + paciente + "\"."));
            return;
        }
        String minutos = c.getExpiraEn() != null && c.getEnviadoEn() != null
            ? String.valueOf(java.time.Duration.between(c.getEnviadoEn(), c.getExpiraEn()).toMinutes()) : "?";
        String previo = r.detalle() == null ? "" : r.detalle() + "\n";
        switch (c.getCanal()) {
            case PUSH_CELULAR -> enviarSeguro(() -> messenger.texto(phoneNumberId, destino,
                "📲 Solicitud CoDi enviada" + sim + " a " + paciente + " (…" + ultimos4(c.getTelefonoPaciente()) + ")"
                    + "\nMonto: " + Dinero.moneda(c.getMonto()) + " · vence en " + minutos + " min."
                    + "\nTe aviso en cuanto pague."));
            case QR -> enviarSeguro(() -> messenger.imagenQr(phoneNumberId, destino, r.qrPngBase64(), c.getQrString(),
                previo + "📷 QR CoDi" + sim + " para " + paciente + " · " + Dinero.moneda(c.getMonto())
                    + "\nMuéstralo en pantalla; vence en " + minutos + " min. Te aviso en cuanto pague."));
        }
    }

    private static String ultimos4(String tel) {
        return tel == null || tel.length() < 4 ? "" : tel.substring(tel.length() - 4);
    }

    private static void enviarSeguro(Runnable envio) {
        try {
            envio.run();
        } catch (Exception ex) {
            log.error("No se pudo enviar aviso de cobro por WhatsApp: {}", ex.getMessage(), ex);
        }
    }
}
