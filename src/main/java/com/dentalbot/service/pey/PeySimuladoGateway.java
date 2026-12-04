package com.dentalbot.service.pey;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.stereotype.Service;

import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Pasarela simulada: no llama a Pey. Sirve para desarrollar y probar todo el flujo mientras la CLABE
 * se activa. Los pagos se simulan con {@code POST /api/demo/cobros/{id}/pagar}.
 * <p>
 * Todo lo que pasa por aquí queda marcado como simulado en la base y en los mensajes.
 */
@Service
@ConditionalOnProperty(name = "app.pey.modo", havingValue = "SIMULADO", matchIfMissing = true)
public class PeySimuladoGateway implements PasarelaCodi {

    private static final Logger log = LoggerFactory.getLogger(PeySimuladoGateway.class);

    private final Map<String, Boolean> pagadas = new ConcurrentHashMap<>();

    @Override
    public RespuestaPush solicitarCobroCelular(SolicitudCobro s) {
        String tx = "sim_tx_" + UUID.randomUUID();
        pagadas.put(tx, false);
        log.warn("[SIMULADO] Solicitud CoDi por {} a {} ({}). transactionId={}", s.monto(), s.telefono10Digitos(),
            s.concepto(), tx);
        return new RespuestaPush(tx, "SIM" + Math.abs(tx.hashCode()));
    }

    @Override
    public RespuestaQr generarQr(SolicitudCobro s) {
        String qr = "sim_qr_" + UUID.randomUUID();
        pagadas.put(qr, false);
        log.warn("[SIMULADO] QR CoDi por {} ({}). id={}", s.monto(), s.concepto(), qr);
        return new RespuestaQr(qr, "CODI-SIMULADO|" + s.monto() + "|" + s.concepto(), null);
    }

    @Override
    public EstadoPago consultarTransaccion(String transactionId) {
        boolean pagada = Boolean.TRUE.equals(pagadas.get(transactionId));
        return new EstadoPago(transactionId, pagada, null, pagada ? "PAID" : "PENDING");
    }

    @Override
    public List<EstadoPago> consultarPagosQr(String qrId) {
        return Boolean.TRUE.equals(pagadas.get(qrId))
            ? List.of(new EstadoPago("sim_tx_" + qrId, true, null, "PAID"))
            : List.of();
    }

    /** Marca una transacción (o un QR) simulado como pagada (la consulta de respaldo la verá como PAID). */
    public void marcarPagada(String transactionId) {
        pagadas.put(transactionId, true);
    }

    @Override
    public boolean esSimulada() {
        return true;
    }
}
