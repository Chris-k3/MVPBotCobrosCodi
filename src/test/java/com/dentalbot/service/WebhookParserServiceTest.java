package com.dentalbot.service;

import com.dentalbot.dto.whatsapp.EventoWhatsAppDTO;
import com.dentalbot.dto.whatsapp.EventoWhatsAppDTO.TipoEvento;
import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.junit.jupiter.MockitoExtension;

import java.util.Map;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Suite de pruebas unitarias para {@link WebhookParserService}.
 * <p>
 * Valida la resiliencia en el desempaquetado de estructuras JSON anidadas
 * reales de Meta WhatsApp Cloud API v21.0 sin levantar contexto de base de datos.
 */
@ExtendWith(MockitoExtension.class)
class WebhookParserServiceTest {

    private WebhookParserService webhookParserService;
    private ObjectMapper objectMapper;

    @BeforeEach
    void setUp() {
        webhookParserService = new WebhookParserService();
        objectMapper = new ObjectMapper();
    }

    private Map<String, Object> parseJson(String json) {
        try {
            return objectMapper.readValue(json, new TypeReference<Map<String, Object>>() {});
        } catch (Exception e) {
            throw new RuntimeException("Error parsing test JSON fixture", e);
        }
    }

    @Test
    @DisplayName("Test 1: Extracción correcta de nota de voz .ogg")
    void testParsearNotaDeVozOgg() {
        String jsonPayload = """
            {
              "object": "whatsapp_business_account",
              "entry": [
                {
                  "id": "100200300400500",
                  "changes": [
                    {
                      "value": {
                        "messaging_product": "whatsapp",
                        "metadata": {
                          "display_phone_number": "525500112233",
                          "phone_number_id": "109876543210987"
                        },
                        "contacts": [
                          {
                            "profile": {
                              "name": "Dr. Juan Perez"
                            },
                            "wa_id": "5215512345678"
                          }
                        ],
                        "messages": [
                          {
                            "from": "5215512345678",
                            "id": "wamid.HBgNNTIxNTUxMjM0NTY3OBUCABEYEkFDMTIzNDU2Nzg5MEFCQ0RFRgA=",
                            "timestamp": "1728950400",
                            "type": "audio",
                            "audio": {
                              "mime_type": "audio/ogg; codecs=opus",
                              "sha256": "abcdef1234567890abcdef1234567890abcdef1234567890abcdef1234567890",
                              "id": "media_audio_ogg_99999",
                              "voice": true
                            }
                          }
                        ]
                      },
                      "field": "messages"
                    }
                  ]
                }
              ]
            }
            """;

        Map<String, Object> payload = parseJson(jsonPayload);
        Optional<EventoWhatsAppDTO> resultado = webhookParserService.parsearPayload(payload);

        assertTrue(resultado.isPresent(), "El evento de nota de voz debe estar presente");
        EventoWhatsAppDTO evento = resultado.get();

        assertEquals(TipoEvento.AUDIO, evento.tipoEvento());
        assertEquals("wamid.HBgNNTIxNTUxMjM0NTY3OBUCABEYEkFDMTIzNDU2Nzg5MEFCQ0RFRgA=", evento.wamid());
        assertEquals("5215512345678", evento.telefonoRemitente());
        assertEquals("109876543210987", evento.phoneNumberIdReceptor());
        assertEquals("media_audio_ogg_99999", evento.mediaId());
        assertEquals("audio/ogg; codecs=opus", evento.mimeType());
        assertNull(evento.textoMensaje());
        assertNull(evento.botonPayloadId());
    }

    @Test
    @DisplayName("Test 2: Extracción correcta de imagen .jpeg")
    void testParsearImagenJpeg() {
        String jsonPayload = """
            {
              "object": "whatsapp_business_account",
              "entry": [
                {
                  "id": "100200300400500",
                  "changes": [
                    {
                      "value": {
                        "messaging_product": "whatsapp",
                        "metadata": {
                          "display_phone_number": "525500112233",
                          "phone_number_id": "109876543210987"
                        },
                        "contacts": [
                          {
                            "profile": {
                              "name": "Dra. Laura"
                            },
                            "wa_id": "5215587654321"
                          }
                        ],
                        "messages": [
                          {
                            "from": "5215587654321",
                            "id": "wamid.HBgNNTIxNTU4NzY1NDMyMRUCABEYEkZFRDk4NzY1NDMyMUFCQ0RFRgA=",
                            "timestamp": "1728950405",
                            "type": "image",
                            "image": {
                              "mime_type": "image/jpeg",
                              "sha256": "fedcba0987654321fedcba0987654321fedcba0987654321fedcba0987654321",
                              "id": "media_image_jpeg_88888"
                            }
                          }
                        ]
                      },
                      "field": "messages"
                    }
                  ]
                }
              ]
            }
            """;

        Map<String, Object> payload = parseJson(jsonPayload);
        Optional<EventoWhatsAppDTO> resultado = webhookParserService.parsearPayload(payload);

        assertTrue(resultado.isPresent(), "El evento de imagen debe estar presente");
        EventoWhatsAppDTO evento = resultado.get();

        assertEquals(TipoEvento.IMAGEN, evento.tipoEvento());
        assertEquals("wamid.HBgNNTIxNTU4NzY1NDMyMRUCABEYEkZFRDk4NzY1NDMyMUFCQ0RFRgA=", evento.wamid());
        assertEquals("5215587654321", evento.telefonoRemitente());
        assertEquals("109876543210987", evento.phoneNumberIdReceptor());
        assertEquals("media_image_jpeg_88888", evento.mediaId());
        assertEquals("image/jpeg", evento.mimeType());
        assertNull(evento.textoMensaje());
        assertNull(evento.botonPayloadId());
    }

    @Test
    @DisplayName("Test 3: Clic en botón interactivo CONFIRM_<UUID>")
    void testParsearBotonInteractivo() {
        String jsonPayload = """
            {
              "object": "whatsapp_business_account",
              "entry": [
                {
                  "id": "100200300400500",
                  "changes": [
                    {
                      "value": {
                        "messaging_product": "whatsapp",
                        "metadata": {
                          "display_phone_number": "525500112233",
                          "phone_number_id": "109876543210987"
                        },
                        "contacts": [
                          {
                            "profile": {
                              "name": "Dr. Roberto"
                            },
                            "wa_id": "5215511223344"
                          }
                        ],
                        "messages": [
                          {
                            "context": {
                              "from": "525500112233",
                              "id": "wamid.HBgNNTUxMjM0NTY3ODkwFQIAERgSQk9UX01FU1NBR0VfSUQxMjMA"
                            },
                            "from": "5215511223344",
                            "id": "wamid.HBgNNTIxNTUxMTIyMzM0NBUCABEYEkJUTl9SRVBMWV8wMDAwMDAwMQA=",
                            "timestamp": "1728950410",
                            "type": "interactive",
                            "interactive": {
                              "type": "button_reply",
                              "button_reply": {
                                "id": "CONFIRM_e0a3b2c1-4d5e-6f7a-8b9c-0d1e2f3a4b5c",
                                "title": "✅ Confirmar"
                              }
                            }
                          }
                        ]
                      },
                      "field": "messages"
                    }
                  ]
                }
              ]
            }
            """;

        Map<String, Object> payload = parseJson(jsonPayload);
        Optional<EventoWhatsAppDTO> resultado = webhookParserService.parsearPayload(payload);

        assertTrue(resultado.isPresent(), "El evento de botón interactivo debe estar presente");
        EventoWhatsAppDTO evento = resultado.get();

        assertEquals(TipoEvento.BOTON_INTERACTIVO, evento.tipoEvento());
        assertEquals("CONFIRM_e0a3b2c1-4d5e-6f7a-8b9c-0d1e2f3a4b5c", evento.botonPayloadId());
        assertEquals("wamid.HBgNNTIxNTUxMTIyMzM0NBUCABEYEkJUTl9SRVBMWV8wMDAwMDAwMQA=", evento.wamid());
        assertEquals("5215511223344", evento.telefonoRemitente());
        assertEquals("109876543210987", evento.phoneNumberIdReceptor());
        assertNull(evento.mediaId());
        assertNull(evento.mimeType());
        assertNull(evento.textoMensaje());
    }

    @Test
    @DisplayName("Test 4: Mensaje de texto 'corte'")
    void testParsearMensajeTextoCorte() {
        String jsonPayload = """
            {
              "object": "whatsapp_business_account",
              "entry": [
                {
                  "id": "100200300400500",
                  "changes": [
                    {
                      "value": {
                        "messaging_product": "whatsapp",
                        "metadata": {
                          "display_phone_number": "525500112233",
                          "phone_number_id": "109876543210987"
                        },
                        "contacts": [
                          {
                            "profile": {
                              "name": "Dr. Juan Perez"
                            },
                            "wa_id": "5215512345678"
                          }
                        ],
                        "messages": [
                          {
                            "from": "5215512345678",
                            "id": "wamid.HBgNNTIxNTUxMjM0NTY3OBUCABEYEkZFRDAwMTExMjIyMzMzNAA=",
                            "timestamp": "1728950415",
                            "type": "text",
                            "text": {
                              "body": "corte"
                            }
                          }
                        ]
                      },
                      "field": "messages"
                    }
                  ]
                }
              ]
            }
            """;

        Map<String, Object> payload = parseJson(jsonPayload);
        Optional<EventoWhatsAppDTO> resultado = webhookParserService.parsearPayload(payload);

        assertTrue(resultado.isPresent(), "El evento de texto debe estar presente");
        EventoWhatsAppDTO evento = resultado.get();

        assertEquals(TipoEvento.TEXTO, evento.tipoEvento());
        assertEquals("corte", evento.textoMensaje());
        assertEquals("wamid.HBgNNTIxNTUxMjM0NTY3OBUCABEYEkZFRDAwMTExMjIyMzMzNAA=", evento.wamid());
        assertEquals("5215512345678", evento.telefonoRemitente());
        assertEquals("109876543210987", evento.phoneNumberIdReceptor());
        assertNull(evento.mediaId());
        assertNull(evento.mimeType());
        assertNull(evento.botonPayloadId());
    }

    @Test
    @DisplayName("Test 5: Evento de estado 'read' ignorado sin lanzar NullPointerException")
    void testIgnorarEventoDeEstadoRead() {
        String jsonPayload = """
            {
              "object": "whatsapp_business_account",
              "entry": [
                {
                  "id": "100200300400500",
                  "changes": [
                    {
                      "value": {
                        "messaging_product": "whatsapp",
                        "metadata": {
                          "display_phone_number": "525500112233",
                          "phone_number_id": "109876543210987"
                        },
                        "statuses": [
                          {
                            "id": "wamid.HBgNNTIxNTUxMjM0NTY3OBUCABEYEkFDMTIzNDU2Nzg5MEFCQ0RFRgA=",
                            "status": "read",
                            "timestamp": "1728950420",
                            "recipient_id": "5215512345678",
                            "conversation": {
                              "id": "c1a2b3c4d5e6f7a8b9",
                              "origin": {
                                "type": "user_initiated"
                              }
                            },
                            "pricing": {
                              "billable": true,
                              "pricing_model": "CBP",
                              "category": "service"
                            }
                          }
                        ]
                      },
                      "field": "messages"
                    }
                  ]
                }
              ]
            }
            """;

        Map<String, Object> payload = parseJson(jsonPayload);
        Optional<EventoWhatsAppDTO> resultado = webhookParserService.parsearPayload(payload);

        assertNotNull(resultado, "El resultado de parsearPayload no debe ser null");
        assertFalse(resultado.isPresent(), "Los eventos de estado deben retornar Optional.empty()");
    }
}
