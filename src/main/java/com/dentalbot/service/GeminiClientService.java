package com.dentalbot.service;

import com.dentalbot.config.AppProperties;
import com.dentalbot.dto.gemini.ExtraccionFinancieraDTO;
import com.dentalbot.dto.gemini.ExtraccionFinancieraDTO.ItemMovimientoDTO;
import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.stereotype.Service;
import org.springframework.web.client.RestClient;

import java.util.Base64;
import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.stream.Collectors;

/**
 * Cliente HTTP para interactuar con Google Gemini Multimodal API (v1beta).
 * <p>
 * Envía archivos de audio o imagen codificados en Base64 con inline_data y solicita
 * estructuración en JSON con responseMimeType: "application/json".
 * Deserializa la respuesta hacia {@link ExtraccionFinancieraDTO}.
 * Utiliza exclusivamente {@link RestClient}.
 */
@Service
public class GeminiClientService {

    private static final Logger log = LoggerFactory.getLogger(GeminiClientService.class);

    private final RestClient geminiRestClient;
    private final AppProperties appProperties;
    private final ObjectMapper objectMapper;

    public GeminiClientService(
            @Qualifier("geminiRestClient") RestClient geminiRestClient,
            AppProperties appProperties,
            ObjectMapper objectMapper) {
        this.geminiRestClient = geminiRestClient;
        this.appProperties = appProperties;
        this.objectMapper = objectMapper;
    }

    /**
     * Extrae movimientos financieros a partir de un mensaje de texto libre dictado o escrito por el usuario.
     *
     * @param textoMensaje         Texto con la descripción de los movimientos financieros.
     * @param nombresEspecialistas Lista de nombres de especialistas activos en la clínica para matching.
     * @return DTO con la lista de movimientos extraídos por Gemini.
     */
    public ExtraccionFinancieraDTO extraerMovimientosDesdeTexto(
            String textoMensaje,
            List<String> nombresEspecialistas) {

        if (textoMensaje == null || textoMensaje.isBlank()) {
            log.warn("textoMensaje está vacío o nulo en extraerMovimientosDesdeTexto");
            return new ExtraccionFinancieraDTO(Collections.emptyList());
        }

        log.info("Iniciando extracción financiera desde texto con Gemini. Longitud: {} caracteres",
                textoMensaje.length());

        String prompt = construirPrompt(nombresEspecialistas);
        Map<String, Object> systemPart = Map.of("text", prompt);
        Map<String, Object> userTextPart = Map.of("text", "Mensaje del usuario:\n" + textoMensaje);

        Map<String, Object> content = Map.of("parts", List.of(systemPart, userTextPart));
        return invocarGeminiApi(List.of(content));
    }

    /**
     * Extrae movimientos financieros de un archivo multimedia (audio o imagen) dictado por el odontólogo.
     *
     * @param mediaBytes           Arreglo de bytes del archivo multimedia.
     * @param mimeType             Tipo MIME del archivo (ej. "audio/ogg", "image/jpeg").
     * @param nombresEspecialistas Lista de nombres de especialistas activos en la clínica para matching.
     * @return DTO con la lista de movimientos extraídos por Gemini.
     */
    public ExtraccionFinancieraDTO extraerMovimientos(
            byte[] mediaBytes,
            String mimeType,
            List<String> nombresEspecialistas) {

        if (mediaBytes == null || mediaBytes.length == 0) {
            log.warn("mediaBytes está vacío o nulo en extraerMovimientos");
            return new ExtraccionFinancieraDTO(Collections.emptyList());
        }

        String effectiveMimeType = (mimeType != null && !mimeType.isBlank())
                ? mimeType
                : "audio/ogg";

        log.info("Iniciando extracción financiera con Gemini. MimeType: {}, Tamaño: {} bytes",
                effectiveMimeType, mediaBytes.length);

        String prompt = construirPrompt(nombresEspecialistas);
        String base64Data = Base64.getEncoder().encodeToString(mediaBytes);

        // Estructura de la petición Gemini Multimodal con inline_data y responseMimeType
        Map<String, Object> inlineData = Map.of(
                "mime_type", effectiveMimeType,
                "data", base64Data
        );

        Map<String, Object> textPart = Map.of("text", prompt);
        Map<String, Object> mediaPart = Map.of("inline_data", inlineData);

        Map<String, Object> content = Map.of("parts", List.of(textPart, mediaPart));
        return invocarGeminiApi(List.of(content));
    }

    private ExtraccionFinancieraDTO invocarGeminiApi(List<Map<String, Object>> contents) {
        Map<String, Object> generationConfig = Map.of(
                "temperature", 0.1,
                "responseMimeType", "application/json"
        );

        Map<String, Object> requestPayload = Map.of(
                "contents", contents,
                "generationConfig", generationConfig
        );

        String model = appProperties.gemini().model();
        if (model == null || model.isBlank()) {
            model = "gemini-2.5-flash";
        }
        String modelPath = model.startsWith("models/") ? model : "models/" + model;
        String uri = "/" + modelPath + ":generateContent?key=" + appProperties.gemini().apiKey();

        try {
            log.debug("Enviando petición a Gemini API en endpoint: {}", modelPath);
            String responseJson = geminiRestClient.post()
                    .uri(uri)
                    .body(requestPayload)
                    .retrieve()
                    .body(String.class);

            return parsearRespuestaGemini(responseJson);

        } catch (Exception ex) {
            log.error("Error al invocar o parsear respuesta de Gemini API: {}", ex.getMessage(), ex);
            throw new RuntimeException("Error en comunicación con Gemini API: " + ex.getMessage(), ex);
        }
    }

    private String construirPrompt(List<String> nombresEspecialistas) {
        String especialistasFormateados;
        if (nombresEspecialistas == null || nombresEspecialistas.isEmpty()) {
            especialistasFormateados = "- Ninguno registrado.";
        } else {
            especialistasFormateados = nombresEspecialistas.stream()
                    .filter(Objects::nonNull)
                    .map(nombre -> "- " + nombre)
                    .collect(Collectors.joining("\n"));
        }

        return """
            Eres un asistente financiero especializado en clínicas dentales.
            Tu tarea es analizar el archivo adjunto (audio o imagen) y extraer todos los movimientos financieros (ingresos o egresos).

            Lista de especialistas válidos en la clínica:
            %s

            Reglas estrictas de extracción:
            1. Extrae cada movimiento financiero mencionado. Un mensaje puede contener uno o más movimientos.
            2. Para cada movimiento, determina:
               - tipo: "INGRESO" (pago de paciente, abono a tratamiento, consulta, etc.) o "EGRESO" (pago a proveedores, insumos, laboratorio, gastos generales, etc.).
               - categoria: Concepto del tratamiento o gasto (ej. "Ortodoncia", "Limpieza", "Resina", "Material dental", "Laboratorio").
               - pacienteOProveedor: Nombre del paciente (si es ingreso) o proveedor (si es egreso), si se menciona; si no, null.
               - nombreEspecialista: Si el movimiento corresponde a un especialista de la lista de especialistas válidos (por nombre o alias), asígnalo exactamente con su nombre de la lista. Si no aplica o no se menciona, null.
               - montoBruto: Monto total del tratamiento o gasto como número decimal (ej. 2000.00). Si no hay monto identificable, no inventes números.
               - costoLaboratorio: Si se menciona un costo de laboratorio dental para este trabajo, indícalo como número decimal (ej. 400.00). Si no se menciona o no aplica, debe ser 0.00.
               - metodoPago: "EFECTIVO", "TRANSFERENCIA" o "TARJETA". Si no se especifica, usa "EFECTIVO" por defecto.

            Responde ÚNICAMENTE un objeto JSON válido con la siguiente estructura exacta:
            {
              "movimientos": [
                {
                  "tipo": "INGRESO",
                  "categoria": "Ortodoncia",
                  "pacienteOProveedor": "Juan Pérez",
                  "nombreEspecialista": "Dra. Laura",
                  "montoBruto": 2000.00,
                  "costoLaboratorio": 400.00,
                  "metodoPago": "EFECTIVO"
                }
              ]
            }
            Si no encuentras ningún movimiento financiero claro, devuelve {"movimientos": []}.
            """.formatted(especialistasFormateados);
    }

    private ExtraccionFinancieraDTO parsearRespuestaGemini(String responseJson) throws Exception {
        if (responseJson == null || responseJson.isBlank()) {
            log.warn("Respuesta vacía recibida desde Gemini API");
            return new ExtraccionFinancieraDTO(Collections.emptyList());
        }

        JsonNode rootNode = objectMapper.readTree(responseJson);
        JsonNode candidates = rootNode.path("candidates");
        if (candidates.isMissingNode() || candidates.isEmpty()) {
            log.warn("No se encontraron candidatos en la respuesta de Gemini");
            return new ExtraccionFinancieraDTO(Collections.emptyList());
        }

        JsonNode contentNode = candidates.get(0).path("content");
        JsonNode partsNode = contentNode.path("parts");
        if (partsNode.isMissingNode() || partsNode.isEmpty()) {
            log.warn("No se encontraron partes en el contenido de Gemini");
            return new ExtraccionFinancieraDTO(Collections.emptyList());
        }

        String rawJson = partsNode.get(0).path("text").asText();
        if (rawJson == null || rawJson.isBlank()) {
            log.warn("El texto del candidato de Gemini está vacío");
            return new ExtraccionFinancieraDTO(Collections.emptyList());
        }

        String cleanJson = rawJson.trim();
        if (cleanJson.startsWith("```json")) {
            cleanJson = cleanJson.substring(7);
        } else if (cleanJson.startsWith("```")) {
            cleanJson = cleanJson.substring(3);
        }
        if (cleanJson.endsWith("```")) {
            cleanJson = cleanJson.substring(0, cleanJson.length() - 3);
        }
        cleanJson = cleanJson.trim();

        log.debug("JSON extraído de Gemini a deserializar: {}", cleanJson);

        if (cleanJson.startsWith("[")) {
            List<ItemMovimientoDTO> items = objectMapper.readValue(
                    cleanJson,
                    new TypeReference<List<ItemMovimientoDTO>>() {}
            );
            return new ExtraccionFinancieraDTO(items != null ? items : Collections.emptyList());
        }

        ExtraccionFinancieraDTO dto = objectMapper.readValue(cleanJson, ExtraccionFinancieraDTO.class);
        if (dto == null || dto.movimientos() == null) {
            return new ExtraccionFinancieraDTO(Collections.emptyList());
        }

        return dto;
    }
}
