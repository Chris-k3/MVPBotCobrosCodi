package com.dentalbot.service;

import com.dentalbot.config.AppProperties;
import com.dentalbot.domain.entity.Clinica;
import com.dentalbot.domain.repository.ClinicaRepository;
import com.fasterxml.jackson.databind.JsonNode;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.http.HttpHeaders;
import org.springframework.stereotype.Service;
import org.springframework.web.client.RestClient;

import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.UUID;

/**
 * Cliente HTTP para interactuar con Meta WhatsApp Cloud API v21.0.
 * <p>
 * Implementa la descarga de archivos multimedia en dos pasos,
 * envío de mensajes de texto y envío de botones interactivos de confirmación.
 * Utiliza exclusivamente {@link RestClient}.
 */
@Service
public class WhatsAppClientService {

    private static final Logger log = LoggerFactory.getLogger(WhatsAppClientService.class);

    private final RestClient whatsAppRestClient;
    private final RestClient.Builder restClientBuilder;
    private final AppProperties appProperties;
    private final ClinicaRepository clinicaRepository;

    public WhatsAppClientService(
            @Qualifier("whatsAppRestClient") RestClient whatsAppRestClient,
            RestClient.Builder restClientBuilder,
            AppProperties appProperties,
            ClinicaRepository clinicaRepository) {
        this.whatsAppRestClient = whatsAppRestClient;
        this.restClientBuilder = restClientBuilder;
        this.appProperties = appProperties;
        this.clinicaRepository = clinicaRepository;
    }

    /**
     * Descarga un archivo multimedia (audio .ogg, imagen .jpg/.png) en dos pasos:
     * 1) Consulta GET /{mediaId} en Graph API para obtener la URL temporal de descarga.
     * 2) Descarga el arreglo de bytes autenticando con Bearer Token.
     *
     * @param mediaId Identificador de la media en Meta WhatsApp Cloud API.
     * @return Arreglo de bytes del archivo descargado.
     */
    public byte[] descargarMedia(String mediaId) {
        Objects.requireNonNull(mediaId, "mediaId no puede ser nulo");
        log.info("Iniciando descarga de media en 2 pasos para mediaId: {}", mediaId);

        // Paso 1: Consultar metadata para obtener URL temporal de descarga
        JsonNode mediaInfo = whatsAppRestClient.get()
                .uri("/{mediaId}", mediaId)
                .retrieve()
                .body(JsonNode.class);

        if (mediaInfo == null || !mediaInfo.hasNonNull("url")) {
            throw new IllegalStateException("No se pudo obtener la URL de descarga para mediaId: " + mediaId);
        }

        String downloadUrl = mediaInfo.get("url").asText();
        log.debug("URL temporal obtenida para mediaId {}: {}", mediaId, downloadUrl);

        // Paso 2: Descargar el archivo binario usando la URL obtenida con el token Bearer
        byte[] mediaBytes = restClientBuilder.build()
                .get()
                .uri(downloadUrl)
                .header(HttpHeaders.AUTHORIZATION, "Bearer " + appProperties.whatsapp().accessToken())
                .header(HttpHeaders.USER_AGENT, "DentalFinanceBot/1.0")
                .retrieve()
                .body(byte[].class);

        if (mediaBytes == null || mediaBytes.length == 0) {
            throw new IllegalStateException("El archivo descargado está vacío para mediaId: " + mediaId);
        }

        log.info("Media descargada exitosamente para mediaId: {} ({} bytes)", mediaId, mediaBytes.length);
        return mediaBytes;
    }

    /**
     * Envía un mensaje interactivo con el resumen del lote financiero y dos botones:
     * [✅ Confirmar] (CONFIRM_<loteId>) y [🗑️ Descartar] (CANCEL_<loteId>).
     *
     * @param telefonoDestino Número de teléfono de destino (formato internacional).
     * @param textoResumen    Texto descriptivo con el desglose de los movimientos.
     * @param loteId          UUID del lote de confirmación.
     */
    public void enviarBotonesConfirmacion(String telefonoDestino, String textoResumen, UUID loteId) {
        enviarBotonesConfirmacion(resolveDefaultPhoneNumberId(), telefonoDestino, textoResumen, loteId);
    }

    /**
     * Envía botones interactivos de confirmación especificando el phoneNumberId del emisor.
     *
     * @param phoneNumberId   Identificador del número de teléfono en WhatsApp Cloud API.
     * @param telefonoDestino Número de teléfono de destino.
     * @param textoResumen    Texto de resumen del lote.
     * @param loteId          UUID del lote de confirmación.
     */
    public void enviarBotonesConfirmacion(String phoneNumberId, String telefonoDestino, String textoResumen, UUID loteId) {
        Objects.requireNonNull(telefonoDestino, "telefonoDestino no puede ser nulo");
        Objects.requireNonNull(textoResumen, "textoResumen no puede ser nulo");
        Objects.requireNonNull(loteId, "loteId no puede ser nulo");

        String senderPhoneId = (phoneNumberId != null && !phoneNumberId.isBlank())
                ? phoneNumberId
                : resolveDefaultPhoneNumberId();

        String recipient = normalizarTelefonoMeta(telefonoDestino);
        log.info("Enviando botones interactivos de confirmación a {} para lote {}", recipient, loteId);

        Map<String, Object> buttonConfirm = Map.of(
                "type", "reply",
                "reply", Map.of(
                        "id", "CONFIRM_" + loteId,
                        "title", "✅ Confirmar"
                )
        );

        Map<String, Object> buttonCancel = Map.of(
                "type", "reply",
                "reply", Map.of(
                        "id", "CANCEL_" + loteId,
                        "title", "🗑️ Descartar"
                )
        );

        Map<String, Object> interactive = Map.of(
                "type", "button",
                "body", Map.of("text", textoResumen),
                "action", Map.of("buttons", List.of(buttonConfirm, buttonCancel))
        );

        Map<String, Object> payload = Map.of(
                "messaging_product", "whatsapp",
                "recipient_type", "individual",
                "to", recipient,
                "type", "interactive",
                "interactive", interactive
        );

        whatsAppRestClient.post()
                .uri("/{phoneNumberId}/messages", senderPhoneId)
                .body(payload)
                .retrieve()
                .toBodilessEntity();

        log.info("Botones interactivos enviados exitosamente a {}", recipient);
    }

    /**
     * Envía un mensaje de texto plano al teléfono de destino.
     *
     * @param telefonoDestino Número de teléfono de destino.
     * @param mensaje         Contenido textual a enviar.
     */
    public void enviarTexto(String telefonoDestino, String mensaje) {
        enviarTexto(resolveDefaultPhoneNumberId(), telefonoDestino, mensaje);
    }

    /**
     * Envía un mensaje de texto plano especificando el phoneNumberId del emisor.
     *
     * @param phoneNumberId   Identificador del número de teléfono en WhatsApp Cloud API.
     * @param telefonoDestino Número de teléfono de destino.
     * @param mensaje         Contenido textual a enviar.
     */
    public void enviarTexto(String phoneNumberId, String telefonoDestino, String mensaje) {
        Objects.requireNonNull(telefonoDestino, "telefonoDestino no puede ser nulo");
        Objects.requireNonNull(mensaje, "mensaje no puede ser nulo");

        String senderPhoneId = (phoneNumberId != null && !phoneNumberId.isBlank())
                ? phoneNumberId
                : resolveDefaultPhoneNumberId();

        String recipient = normalizarTelefonoMeta(telefonoDestino);
        log.info("Enviando mensaje de texto a {}", recipient);

        Map<String, Object> payload = Map.of(
                "messaging_product", "whatsapp",
                "recipient_type", "individual",
                "to", recipient,
                "type", "text",
                "text", Map.of(
                        "preview_url", false,
                        "body", mensaje
                )
        );

        whatsAppRestClient.post()
                .uri("/{phoneNumberId}/messages", senderPhoneId)
                .body(payload)
                .retrieve()
                .toBodilessEntity();

        log.info("Mensaje de texto enviado exitosamente a {}", recipient);
    }

    private String normalizarTelefonoMeta(String telefono) {
        if (telefono != null && telefono.startsWith("521") && telefono.length() == 13) {
            return "52" + telefono.substring(3);
        }
        return telefono;
    }

    private String resolveDefaultPhoneNumberId() {
        if (clinicaRepository != null) {
            return clinicaRepository.findAll().stream()
                    .filter(c -> Boolean.TRUE.equals(c.getActivo()))
                    .findFirst()
                    .map(Clinica::getWhatsappPhoneId)
                    .orElse("me");
        }
        return "me";
    }
}
