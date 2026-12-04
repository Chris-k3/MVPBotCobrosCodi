package com.dentalbot.service;

import com.dentalbot.dto.whatsapp.EventoWhatsAppDTO;
import com.dentalbot.dto.whatsapp.EventoWhatsAppDTO.TipoEvento;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;

import java.util.List;
import java.util.Map;
import java.util.Optional;

/**
 * Parser defensivo del payload del webhook de Meta WhatsApp Cloud API v21.0.
 * <p>
 * Estructura esperada: {@code entry[0].changes[0].value.messages[0]}.
 * Cada nivel se valida con {@code instanceof} para que ningún payload malformado,
 * parcial o de estado ({@code statuses}) provoque {@link NullPointerException} o {@link ClassCastException}.
 * <ul>
 *     <li>Notificaciones de estado (enviado/entregado/leído) o payloads sin {@code messages} → {@link Optional#empty()}.</li>
 *     <li>Mensajes sin {@code id} (wamid) o sin {@code from} → {@link Optional#empty()}.</li>
 *     <li>Tipos soportados: {@code audio}, {@code image}, {@code text}, {@code interactive.button_reply}
 *         (y {@code button} de plantillas) → evento tipado.</li>
 *     <li>Tipos no soportados (video, sticker, location, etc.) → evento {@link TipoEvento#IGNORAR}
 *         conservando wamid y remitente para trazabilidad/idempotencia.</li>
 * </ul>
 */
@Service
public class WebhookParserService {

    private static final Logger log = LoggerFactory.getLogger(WebhookParserService.class);

    public Optional<EventoWhatsAppDTO> parsearPayload(Map<String, Object> payload) {
        try {
            return parsear(payload);
        } catch (RuntimeException ex) {
            // Red de seguridad: un payload inesperado jamás debe tumbar el hilo del webhook.
            log.warn("Payload de WhatsApp no procesable; se ignora. Causa: {}", ex.toString());
            return Optional.empty();
        }
    }

    private Optional<EventoWhatsAppDTO> parsear(Map<String, Object> payload) {
        if (payload == null || payload.isEmpty()) {
            return Optional.empty();
        }

        Map<String, Object> entry = primerMapa(payload.get("entry"));
        if (entry == null) {
            return Optional.empty();
        }

        Map<String, Object> change = primerMapa(entry.get("changes"));
        if (change == null) {
            return Optional.empty();
        }

        Map<String, Object> value = comoMapa(change.get("value"));
        if (value == null) {
            return Optional.empty();
        }

        // RF-02: las confirmaciones de estado (sent/delivered/read) no son mensajes del usuario.
        if (value.containsKey("statuses") && !value.containsKey("messages")) {
            log.debug("Evento de estado de WhatsApp ignorado");
            return Optional.empty();
        }

        Map<String, Object> message = primerMapa(value.get("messages"));
        if (message == null) {
            return Optional.empty();
        }

        String wamid = texto(message.get("id"));
        String remitente = texto(message.get("from"));
        if (wamid == null || remitente == null) {
            log.warn("Mensaje de WhatsApp sin wamid o remitente; se ignora");
            return Optional.empty();
        }

        Map<String, Object> metadata = comoMapa(value.get("metadata"));
        String phoneNumberId = metadata != null ? texto(metadata.get("phone_number_id")) : null;

        String tipo = texto(message.get("type"));
        if (tipo == null) {
            return Optional.of(ignorar(wamid, phoneNumberId, remitente));
        }

        return Optional.of(switch (tipo) {
            case "audio" -> media(message.get("audio"), TipoEvento.AUDIO, wamid, phoneNumberId, remitente);
            case "image" -> media(message.get("image"), TipoEvento.IMAGEN, wamid, phoneNumberId, remitente);
            case "text" -> textoPlano(message.get("text"), wamid, phoneNumberId, remitente);
            case "interactive" -> interactivo(message.get("interactive"), wamid, phoneNumberId, remitente);
            case "button" -> botonPlantilla(message.get("button"), wamid, phoneNumberId, remitente);
            default -> {
                log.info("Tipo de mensaje WhatsApp no soportado '{}' (wamid {}); se marca IGNORAR", tipo, wamid);
                yield ignorar(wamid, phoneNumberId, remitente);
            }
        });
    }

    // =====================================================================================
    // Extractores por tipo
    // =====================================================================================

    private EventoWhatsAppDTO media(Object nodo, TipoEvento tipoEvento, String wamid, String phoneNumberId,
                                    String remitente) {
        Map<String, Object> media = comoMapa(nodo);
        String mediaId = media != null ? texto(media.get("id")) : null;
        if (mediaId == null) {
            log.warn("Mensaje {} sin media id (wamid {}); se marca IGNORAR", tipoEvento, wamid);
            return ignorar(wamid, phoneNumberId, remitente);
        }
        String mimeType = texto(media.get("mime_type"));
        return new EventoWhatsAppDTO(wamid, phoneNumberId, remitente, tipoEvento, mediaId, mimeType, null, null);
    }

    private EventoWhatsAppDTO textoPlano(Object nodo, String wamid, String phoneNumberId, String remitente) {
        Map<String, Object> text = comoMapa(nodo);
        String body = text != null ? texto(text.get("body")) : null;
        if (body == null) {
            return ignorar(wamid, phoneNumberId, remitente);
        }
        return new EventoWhatsAppDTO(wamid, phoneNumberId, remitente, TipoEvento.TEXTO, null, null, body, null);
    }

    private EventoWhatsAppDTO interactivo(Object nodo, String wamid, String phoneNumberId, String remitente) {
        Map<String, Object> interactive = comoMapa(nodo);
        if (interactive == null) {
            return ignorar(wamid, phoneNumberId, remitente);
        }
        Map<String, Object> buttonReply = comoMapa(interactive.get("button_reply"));
        String payloadId = buttonReply != null ? texto(buttonReply.get("id")) : null;
        if (payloadId == null) {
            return ignorar(wamid, phoneNumberId, remitente);
        }
        return new EventoWhatsAppDTO(wamid, phoneNumberId, remitente, TipoEvento.BOTON_INTERACTIVO,
            null, null, null, payloadId);
    }

    /** Respuesta rápida de plantilla: {@code "button": {"payload": "...", "text": "..."}}. */
    private EventoWhatsAppDTO botonPlantilla(Object nodo, String wamid, String phoneNumberId, String remitente) {
        Map<String, Object> button = comoMapa(nodo);
        String payloadId = button != null ? texto(button.get("payload")) : null;
        if (payloadId == null) {
            return ignorar(wamid, phoneNumberId, remitente);
        }
        return new EventoWhatsAppDTO(wamid, phoneNumberId, remitente, TipoEvento.BOTON_INTERACTIVO,
            null, null, null, payloadId);
    }

    private EventoWhatsAppDTO ignorar(String wamid, String phoneNumberId, String remitente) {
        return new EventoWhatsAppDTO(wamid, phoneNumberId, remitente, TipoEvento.IGNORAR, null, null, null, null);
    }

    // =====================================================================================
    // Navegación segura del JSON
    // =====================================================================================

    @SuppressWarnings("unchecked")
    private static Map<String, Object> comoMapa(Object nodo) {
        return nodo instanceof Map<?, ?> mapa ? (Map<String, Object>) mapa : null;
    }

    private static Map<String, Object> primerMapa(Object nodo) {
        if (nodo instanceof List<?> lista && !lista.isEmpty()) {
            return comoMapa(lista.get(0));
        }
        return null;
    }

    private static String texto(Object nodo) {
        if (nodo == null) {
            return null;
        }
        String valor = nodo.toString().trim();
        return valor.isEmpty() ? null : valor;
    }
}
