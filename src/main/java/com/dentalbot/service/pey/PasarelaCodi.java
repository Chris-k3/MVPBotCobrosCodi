package com.dentalbot.service.pey;

import java.math.BigDecimal;
import java.util.List;
import java.util.Map;

/**
 * Puerto hacia la API de Pey. Hay dos implementaciones: {@link PeyHttpGateway} (real) y
 * {@link PeySimuladoGateway} (sin red, para desarrollar mientras la CLABE se activa).
 * Se elige con {@code app.pey.modo}.
 */
public interface PasarelaCodi {

    /** POST /codi/pn: solicitud de cobro CoDi directa al celular del paciente. */
    RespuestaPush solicitarCobroCelular(SolicitudCobro solicitud);

    /** POST /codi/qr: QR CoDi (con imagen PNG en base64) para mostrar en pantalla. */
    RespuestaQr generarQr(SolicitudCobro solicitud);

    /** GET /transaction/{id}: fuente de verdad del estado del pago (push o un pago ya hecho a un QR). */
    EstadoPago consultarTransaccion(String transactionId);

    /**
     * GET /transaction/codi/qr/{idc}: pagos recibidos por un QR. Un QR no es una transacción en Pey:
     * cada pago al QR crea su propia transacción. Lista vacía si nadie ha pagado.
     */
    List<EstadoPago> consultarPagosQr(String qrId);

    boolean esSimulada();

    record SolicitudCobro(
        BigDecimal monto,
        String telefono10Digitos,
        String concepto,
        int expiracionSegundos,
        String numRef,
        Map<String, String> metadata
    ) {}

    record RespuestaPush(String transactionId, String codiId) {}

    /** {@code qrImagePngBase64} puede ser null (Pey lo devuelve solo si se pidió generateImage). */
    record RespuestaQr(String qrId, String qrString, String qrImagePngBase64) {}

    /** {@code pagado} es true cuando Pey reporta status PAID. {@code monto} puede ser null si no viene. */
    record EstadoPago(String transactionId, boolean pagado, BigDecimal monto, String statusOriginal) {}
}
