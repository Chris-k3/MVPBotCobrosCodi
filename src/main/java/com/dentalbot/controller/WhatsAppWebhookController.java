package com.dentalbot.controller;

import com.dentalbot.config.AppProperties;
import com.dentalbot.service.BotOrchestratorService;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;
import java.util.Map;

@RestController
@RequestMapping("/api/webhook/whatsapp")
public class WhatsAppWebhookController {

    private static final Logger log = LoggerFactory.getLogger(WhatsAppWebhookController.class);

    private final BotOrchestratorService botOrchestratorService;
    private final AppProperties appProperties;

    public WhatsAppWebhookController(BotOrchestratorService botOrchestratorService, AppProperties appProperties) {
        this.botOrchestratorService = botOrchestratorService;
        this.appProperties = appProperties;
    }

    /** Reto de verificación de Meta. */
    @GetMapping
    public ResponseEntity<String> verificar(
            @RequestParam(name = "hub.mode", required = false) String mode,
            @RequestParam(name = "hub.verify_token", required = false) String token,
            @RequestParam(name = "hub.challenge", required = false) String challenge) {
        String esperado = appProperties.whatsapp().verifyToken();
        if ("subscribe".equals(mode) && esperado != null && !esperado.isBlank() && esperado.equals(token)) {
            return ResponseEntity.ok(challenge);
        }
        return ResponseEntity.status(HttpStatus.FORBIDDEN).build();
    }

    /** Recepción de eventos: responde 200 de inmediato y procesa en segundo plano. */
    @PostMapping
    public ResponseEntity<Void> recibir(@RequestBody Map<String, Object> payload) {
        registrarEstadosFallidos(payload);
        botOrchestratorService.procesarPayloadWebhookAsync(payload);
        return ResponseEntity.ok().build();
    }

    /**
     * Meta avisa por webhook cuando un mensaje enviado falla al entregarse (value.statuses[].status = failed).
     * Se registra el código y el motivo para poder diagnosticarlo.
     */
    @SuppressWarnings("unchecked")
    static void registrarEstadosFallidos(Map<String, Object> payload) {
        try {
            for (Object entry : lista(payload.get("entry"))) {
                for (Object change : lista(((Map<String, Object>) entry).get("changes"))) {
                    Object value = ((Map<String, Object>) change).get("value");
                    if (!(value instanceof Map<?, ?> v)) {
                        continue;
                    }
                    for (Object st : lista(v.get("statuses"))) {
                        Map<String, Object> estado = (Map<String, Object>) st;
                        if ("failed".equals(estado.get("status"))) {
                            log.warn("WhatsApp no pudo entregar el mensaje {}: {}", estado.get("id"),
                                estado.get("errors"));
                        }
                    }
                }
            }
        } catch (RuntimeException ex) {
            log.debug("No se pudieron revisar los estados del webhook: {}", ex.getMessage());
        }
    }

    private static List<Object> lista(Object o) {
        return o instanceof List<?> l ? List.copyOf(l) : List.of();
    }
}
