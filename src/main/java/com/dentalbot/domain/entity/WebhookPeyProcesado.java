package com.dentalbot.domain.entity;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;

import java.time.LocalDateTime;

/** Registro de webhooks de Pey ya procesados (idempotencia por header {@code webhook-id}). */
@Entity
@Table(name = "webhooks_pey_procesados")
public class WebhookPeyProcesado {

    @Id
    @Column(name = "webhook_id", length = 120)
    private String webhookId;

    @Column(name = "recibido_en", nullable = false)
    private LocalDateTime recibidoEn;

    public WebhookPeyProcesado() {
    }

    public WebhookPeyProcesado(String webhookId, LocalDateTime recibidoEn) {
        this.webhookId = webhookId;
        this.recibidoEn = recibidoEn;
    }

    public String getWebhookId() {
        return webhookId;
    }

    public LocalDateTime getRecibidoEn() {
        return recibidoEn;
    }
}
