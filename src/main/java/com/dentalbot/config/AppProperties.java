package com.dentalbot.config;

import org.springframework.boot.context.properties.ConfigurationProperties;

@ConfigurationProperties(prefix = "app")
public record AppProperties(
    WhatsAppProperties whatsapp,
    GeminiProperties gemini
) {
    public record WhatsAppProperties(
        String apiUrl,
        String accessToken,
        String verifyToken
    ) {}

    public record GeminiProperties(
        String apiUrl,
        String apiKey,
        String model
    ) {}
}
