package com.dentalbot.service.cobros;

import com.dentalbot.config.AppProperties;
import com.dentalbot.dto.cobros.InterpretacionMensajeDTO;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.stereotype.Service;
import org.springframework.web.client.RestClient;

import java.util.Base64;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.stream.Collectors;

/**
 * Gemini como "oídos" del asistente de cobros: de una nota de voz o texto saca la intención
 * (cobrar, corte, comisiones, reenviar…) y los datos del cobro. Nunca calcula dinero.
 * <p>
 * Usa el mismo RestClient y configuración que {@code GeminiClientService}; se separó para no tocar el flujo original.
 */
@Service
public class GeminiIntencionService {

    private static final Logger log = LoggerFactory.getLogger(GeminiIntencionService.class);

    private final RestClient geminiRestClient;
    private final AppProperties appProperties;
    private final ObjectMapper objectMapper;

    public GeminiIntencionService(@Qualifier("geminiRestClient") RestClient geminiRestClient,
                                  AppProperties appProperties, ObjectMapper objectMapper) {
        this.geminiRestClient = geminiRestClient;
        this.appProperties = appProperties;
        this.objectMapper = objectMapper;
    }

    public InterpretacionMensajeDTO interpretarTexto(String texto, List<String> especialistas) {
        Map<String, Object> contenido = Map.of("parts", List.of(
            Map.of("text", prompt(especialistas)),
            Map.of("text", "Mensaje del doctor:\n" + texto)));
        return invocar(contenido);
    }

    public InterpretacionMensajeDTO interpretarMedia(byte[] bytes, String mimeType, List<String> especialistas) {
        String mime = mimeType == null || mimeType.isBlank() ? "audio/ogg" : mimeType;
        Map<String, Object> contenido = Map.of("parts", List.of(
            Map.of("text", prompt(especialistas)),
            Map.of("inline_data", Map.of("mime_type", mime, "data", Base64.getEncoder().encodeToString(bytes)))));
        return invocar(contenido);
    }

    private InterpretacionMensajeDTO invocar(Map<String, Object> contenido) {
        String model = appProperties.gemini().model();
        if (model == null || model.isBlank()) {
            model = "gemini-2.5-flash";
        }
        String path = model.startsWith("models/") ? model : "models/" + model;
        Map<String, Object> request = Map.of(
            "contents", List.of(contenido),
            "generationConfig", Map.of("temperature", 0.1, "responseMimeType", "application/json"));
        try {
            String respuesta = geminiRestClient.post()
                .uri("/" + path + ":generateContent?key=" + appProperties.gemini().apiKey())
                .body(request).retrieve().body(String.class);
            return parsear(respuesta);
        } catch (Exception ex) {
            log.error("Error interpretando mensaje con Gemini: {}", ex.getMessage(), ex);
            throw new IllegalStateException("Gemini no pudo interpretar el mensaje", ex);
        }
    }

    InterpretacionMensajeDTO parsear(String respuesta) throws Exception {
        JsonNode texto = objectMapper.readTree(respuesta).path("candidates").path(0).path("content").path("parts")
            .path(0).path("text");
        String json = texto.asText("").trim();
        if (json.startsWith("```")) {
            json = json.replaceFirst("^```(json)?", "").replaceFirst("```$", "").trim();
        }
        if (json.isEmpty()) {
            return new InterpretacionMensajeDTO("DESCONOCIDA", null, null, null, List.of());
        }
        return objectMapper.readValue(json, InterpretacionMensajeDTO.class);
    }

    static String prompt(List<String> especialistas) {
        String lista = especialistas == null || especialistas.isEmpty() ? "- Ninguno registrado."
            : especialistas.stream().filter(Objects::nonNull).map(n -> "- " + n).collect(Collectors.joining("\n"));
        return """
            Eres el asistente de cobros de una clínica dental en México. Un doctor te habla por WhatsApp
            (nota de voz, foto o texto). Identifica QUÉ quiere y extrae los datos. NUNCA calcules comisiones ni totales.

            Especialistas válidos de la clínica:
            %s

            Intenciones posibles (campo "intencion"):
            - "COBRAR": terminó una consulta y quiere cobrarle al paciente (ej. "consulta finalizada de Juan Pérez,
              endodoncia de 2500 con el Dr. Roberto, teléfono 4421234567", "cóbrale 1500 a Ana").
            - "REGISTRAR": quiere anotar algo que YA se pagó en efectivo, tarjeta o transferencia, o un gasto/egreso.
            - "COBRAR_SALDO": quiere cobrar el resto o una parte más de un tratamiento ya registrado
              (ej. "cóbrale el resto a Juan Pérez", "cóbrale otros 1000 a Juan Pérez").
            - "REENVIAR": quiere reenviar un cobro que el paciente no pagó (ej. "reenvíale el cobro a Juan").
            - "CORTE": pide el corte de caja o resumen del día.
            - "COMISIONES": pregunta por las comisiones de los doctores.
            - "PENDIENTES": pregunta quién no ha pagado o qué cobros siguen pendientes.
            - "CUANTO_LLEVO": pregunta cuánto lleva hoy (ej. "¿cuánto llevo hoy?", "¿cómo voy?").
            - "DESCONOCIDA": nada de lo anterior.

            Campos de nivel superior:
            - "paciente": nombre del paciente para COBRAR_SALDO o REENVIAR; si no, null.
            - "monto": para COBRAR_SALDO, el monto a cobrar ahora si lo dice ("otros 1000" → 1000); "el resto" → null.
            - "telefonoPaciente": si lo dicta para COBRAR_SALDO o REENVIAR, solo dígitos; si no, null.
            - "movimientos": lista (vacía salvo en COBRAR y REGISTRAR).

            Cada movimiento:
            - tipo: "INGRESO" o "EGRESO".
            - categoria: tratamiento o gasto (ej. "Endodoncia", "Limpieza", "Material dental").
            - pacienteOProveedor: nombre del paciente o proveedor, o null.
            - nombreEspecialista: exactamente como aparece en la lista de especialistas, o null.
            - montoBruto: precio total del tratamiento o gasto, número decimal. No inventes montos.
            - costoLaboratorio: costo de laboratorio mencionado, o 0.00.
            - metodoPago: "CODI" si es un cobro (intención COBRAR); si ya se pagó, "EFECTIVO", "TRANSFERENCIA"
              o "TARJETA" (por defecto "EFECTIVO").
            - telefonoPaciente: teléfono del paciente dictado, solo dígitos (ej. "4421234567"), o null.
            - montoACobrar: si dice que hoy solo cobra un anticipo o una parte (ej. "tratamiento de 5000, hoy cóbrale
              1000 de anticipo" → montoBruto 5000, montoACobrar 1000); si cobra todo, null.

            Los números dictados como "dos mil quinientos" son 2500.00. Teléfonos dictados en grupos se unen.

            Responde ÚNICAMENTE JSON válido con esta forma:
            {"intencion":"COBRAR","paciente":null,"monto":null,"telefonoPaciente":null,
             "movimientos":[{"tipo":"INGRESO","categoria":"Endodoncia","pacienteOProveedor":"Juan Pérez",
             "nombreEspecialista":"Dr. Roberto","montoBruto":2500.00,"costoLaboratorio":0.00,"metodoPago":"CODI",
             "telefonoPaciente":"4421234567","montoACobrar":null}]}
            """.formatted(lista);
    }
}
