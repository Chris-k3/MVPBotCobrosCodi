package com.dentalbot.service.pey;

import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.time.Clock;
import java.time.Instant;
import java.util.Base64;

/**
 * Verificación de firma Standard Webhooks (https://www.standardwebhooks.com), el esquema que usa Pey.
 * <p>
 * Firma = base64(HMAC-SHA256(secreto, "{webhook-id}.{webhook-timestamp}.{body}")).
 * El header {@code webhook-signature} trae una o varias firmas separadas por espacio, como "v1,&lt;base64&gt;".
 * El secreto viene como "whsec_&lt;base64&gt;".
 */
public class StandardWebhookVerifier {

    static final long TOLERANCIA_SEGUNDOS = 300;

    private final byte[] llave;
    private final Clock clock;

    public StandardWebhookVerifier(String secreto, Clock clock) {
        if (secreto == null || secreto.isBlank()) {
            throw new IllegalArgumentException("Falta el secreto del webhook (whsec_...)");
        }
        String b64 = secreto.startsWith("whsec_") ? secreto.substring(6) : secreto;
        this.llave = Base64.getDecoder().decode(b64);
        this.clock = clock;
    }

    public boolean esValida(String webhookId, String timestamp, String firmaHeader, String body) {
        if (webhookId == null || timestamp == null || firmaHeader == null || body == null) {
            return false;
        }
        long ts;
        try {
            ts = Long.parseLong(timestamp.trim());
        } catch (NumberFormatException ex) {
            return false;
        }
        long ahora = Instant.now(clock).getEpochSecond();
        if (Math.abs(ahora - ts) > TOLERANCIA_SEGUNDOS) {
            return false;
        }
        byte[] esperada = firmar(webhookId + "." + timestamp.trim() + "." + body);
        for (String parte : firmaHeader.trim().split(" ")) {
            int coma = parte.indexOf(',');
            if (coma < 0 || !"v1".equals(parte.substring(0, coma))) {
                continue;
            }
            byte[] recibida;
            try {
                recibida = Base64.getDecoder().decode(parte.substring(coma + 1));
            } catch (IllegalArgumentException ex) {
                continue;
            }
            if (MessageDigest.isEqual(esperada, recibida)) {
                return true;
            }
        }
        return false;
    }

    /** Genera una firma v1 válida (útil en pruebas y para simular webhooks con curl). */
    public String firmaV1(String webhookId, String timestamp, String body) {
        return "v1," + Base64.getEncoder().encodeToString(firmar(webhookId + "." + timestamp + "." + body));
    }

    private byte[] firmar(String contenido) {
        try {
            Mac mac = Mac.getInstance("HmacSHA256");
            mac.init(new SecretKeySpec(llave, "HmacSHA256"));
            return mac.doFinal(contenido.getBytes(StandardCharsets.UTF_8));
        } catch (Exception ex) {
            throw new IllegalStateException("No se pudo calcular la firma HMAC", ex);
        }
    }
}
