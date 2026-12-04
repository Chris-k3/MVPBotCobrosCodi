package com.dentalbot.config;

import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.web.client.RestClient;

@Configuration
@EnableConfigurationProperties(AppProperties.class)
public class RestClientConfig {

    @Bean
    public RestClient.Builder restClientBuilder() {
        return RestClient.builder();
    }

    @Bean(name = "whatsAppRestClient")
    public RestClient whatsAppRestClient(RestClient.Builder builder, AppProperties appProperties) {
        return builder
            .baseUrl(appProperties.whatsapp().apiUrl())
            .defaultHeader(HttpHeaders.AUTHORIZATION, "Bearer " + appProperties.whatsapp().accessToken())
            .defaultHeader(HttpHeaders.CONTENT_TYPE, MediaType.APPLICATION_JSON_VALUE)
            .build();
    }

    @Bean(name = "geminiRestClient")
    public RestClient geminiRestClient(RestClient.Builder builder, AppProperties appProperties) {
        return builder
            .baseUrl(appProperties.gemini().apiUrl())
            .defaultHeader(HttpHeaders.CONTENT_TYPE, MediaType.APPLICATION_JSON_VALUE)
            .build();
    }
}
