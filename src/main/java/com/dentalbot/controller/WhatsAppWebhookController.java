package com.dentalbot.controller;

import com.dentalbot.config.AppProperties;
import com.dentalbot.service.BotOrchestratorService;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.util.Map;

@RestController
@RequestMapping("/api/webhook/whatsapp")
public class WhatsAppWebhookController {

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
        botOrchestratorService.procesarPayloadWebhookAsync(payload);
        return ResponseEntity.ok().build();
    }
}
