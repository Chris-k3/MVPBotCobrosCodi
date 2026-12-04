package com.dentalbot.config;

import org.springframework.boot.context.properties.ConfigurationProperties;

import java.math.BigDecimal;

/**
 * Configuración de la integración CoDi con la API de Pey (bloque {@code app.pey} del application.yml).
 *
 * @param modo               SIMULADO (por defecto, no llama a Pey) o REAL.
 * @param apiUrl             Base de la API, https://api.pey.mx
 * @param apiKey             API key del portal de Pey (variable de entorno PEY_API_KEY).
 * @param webhookSecret      Secreto whsec_... del webhook registrado en el portal (PEY_WEBHOOK_SECRET).
 * @param bankAccountId      ULID de la cuenta bancaria con codiStatus ACTIVE. Opcional si solo hay una.
 * @param expiracionSegundos Vigencia de cada solicitud CoDi. Pey exige mínimo 360.
 * @param maxIntentos        Máximo de envíos por cobro (original + reenvíos).
 * @param porcentajeTerminal Comisión típica de una terminal bancaria, para estimar el ahorro en el corte.
 */
@ConfigurationProperties(prefix = "app.pey")
public record PeyProperties(
    String modo,
    String apiUrl,
    String apiKey,
    String webhookSecret,
    String bankAccountId,
    Integer expiracionSegundos,
    Integer maxIntentos,
    BigDecimal porcentajeTerminal
) {
    public static final int EXPIRACION_MINIMA = 360;

    public PeyProperties {
        modo = (modo == null || modo.isBlank()) ? "SIMULADO" : modo.trim().toUpperCase();
        apiUrl = (apiUrl == null || apiUrl.isBlank()) ? "https://api.pey.mx" : apiUrl;
        expiracionSegundos = expiracionSegundos == null ? 600 : Math.max(EXPIRACION_MINIMA, expiracionSegundos);
        maxIntentos = maxIntentos == null ? 3 : maxIntentos;
        porcentajeTerminal = porcentajeTerminal == null ? new BigDecimal("3.50") : porcentajeTerminal;
    }

    public boolean simulado() {
        return !"REAL".equals(modo);
    }
}
