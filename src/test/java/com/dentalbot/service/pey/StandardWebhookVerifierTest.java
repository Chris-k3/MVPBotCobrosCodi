package com.dentalbot.service.pey;

import org.junit.jupiter.api.Test;

import java.nio.charset.StandardCharsets;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.Base64;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class StandardWebhookVerifierTest {

    private static final String SECRETO = "whsec_" + Base64.getEncoder()
        .encodeToString("llave-de-prueba-32-bytes-123456".getBytes(StandardCharsets.UTF_8));
    private static final Instant AHORA = Instant.parse("2026-12-05T18:00:00Z");
    private static final String TS = String.valueOf(AHORA.getEpochSecond());
    private static final String BODY = "{\"type\":\"codi.payment.received\",\"data\":{\"transactionId\":\"tx_1\"}}";

    private final StandardWebhookVerifier verifier =
        new StandardWebhookVerifier(SECRETO, Clock.fixed(AHORA, ZoneOffset.UTC));

    @Test
    void firmaValidaSeAcepta() {
        String firma = verifier.firmaV1("msg_1", TS, BODY);
        assertTrue(verifier.esValida("msg_1", TS, firma, BODY));
    }

    @Test
    void aceptaVariasFirmasSiUnaCoincide() {
        String firma = "v1,AAAA " + verifier.firmaV1("msg_1", TS, BODY);
        assertTrue(verifier.esValida("msg_1", TS, firma, BODY));
    }

    @Test
    void bodyAlteradoSeRechaza() {
        String firma = verifier.firmaV1("msg_1", TS, BODY);
        assertFalse(verifier.esValida("msg_1", TS, firma, BODY.replace("tx_1", "tx_2")));
    }

    @Test
    void timestampViejoSeRechaza() {
        String viejo = String.valueOf(AHORA.getEpochSecond() - 600);
        String firma = verifier.firmaV1("msg_1", viejo, BODY);
        assertFalse(verifier.esValida("msg_1", viejo, firma, BODY));
    }

    @Test
    void headersFaltantesSeRechazan() {
        assertFalse(verifier.esValida(null, TS, "v1,xx", BODY));
        assertFalse(verifier.esValida("msg_1", "no-numero", "v1,xx", BODY));
        assertFalse(verifier.esValida("msg_1", TS, "v2,xx", BODY));
    }
}
