package com.dentalbot.controller;

import com.dentalbot.service.cobros.ConciliacionCodiService;
import com.dentalbot.service.cobros.ConciliacionCodiService.ResultadoWebhook;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/**
 * Webhook de Pey (registrar en portal.pey.mx → Desarrollador → engrane de la API key → Crear Webhook, como https://&lt;tu-dominio&gt;/api/webhook/pey).
 * Firma Standard Webhooks: headers webhook-id, webhook-timestamp y webhook-signature.
 * Se recibe el body como String para verificar la firma sobre los bytes exactos.
 */
@RestController
@RequestMapping("/api/webhook/pey")
public class PeyWebhookController {

    private final ConciliacionCodiService conciliacion;

    public PeyWebhookController(ConciliacionCodiService conciliacion) {
        this.conciliacion = conciliacion;
    }

    @PostMapping
    public ResponseEntity<Void> recibir(@RequestHeader(name = "webhook-id", required = false) String id,
                                        @RequestHeader(name = "webhook-timestamp", required = false) String timestamp,
                                        @RequestHeader(name = "webhook-signature", required = false) String firma,
                                        @RequestBody String body) {
        ResultadoWebhook r = conciliacion.procesarWebhook(id, timestamp, firma, body);
        return r == ResultadoWebhook.FIRMA_INVALIDA
            ? ResponseEntity.status(HttpStatus.UNAUTHORIZED).build()
            : ResponseEntity.ok().build();
    }
}
