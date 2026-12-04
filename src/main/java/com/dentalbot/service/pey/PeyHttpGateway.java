package com.dentalbot.service.pey;

import com.dentalbot.config.PeyProperties;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.stereotype.Service;
import org.springframework.web.client.RestClient;
import org.springframework.web.client.RestClientResponseException;

import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Cliente real de la API CoDi de Pey (https://docs.pey.mx). Activo con {@code app.pey.modo=REAL}.
 * <p>
 * No hay sandbox: Pey recomienda probar en producción con $0.01 MXN.
 * <ul>
 *   <li>POST /codi/pn → 200 {transactionId, codiId}. amount &gt; 0 (MXN, decimal), phoneNumber de 10 dígitos.</li>
 *   <li>POST /codi/qr → 201 {id (IDC de Banxico), qrString, qrImage}. concept máx. 40, numRef ^[0-9]{1,7}$.</li>
 *   <li>expiration en segundos: mínimo 360.</li>
 *   <li>bankAccountId es opcional: sin él Pey usa la cuenta ligada a la API key.</li>
 *   <li>Errores: {"error": {"message", "type", "requestId"}}.</li>
 * </ul>
 */
@Service
@ConditionalOnProperty(name = "app.pey.modo", havingValue = "REAL")
public class PeyHttpGateway implements PasarelaCodi {

    private static final Logger log = LoggerFactory.getLogger(PeyHttpGateway.class);
    static final int MAX_CONCEPTO = 40;

    private final RestClient restClient;
    private final PeyProperties props;
    private final ObjectMapper objectMapper;

    public PeyHttpGateway(RestClient.Builder builder, PeyProperties props, ObjectMapper objectMapper) {
        this.props = props;
        this.objectMapper = objectMapper;
        this.restClient = builder.clone()
            .baseUrl(props.apiUrl())
            .defaultHeader(HttpHeaders.AUTHORIZATION, "Bearer " + props.apiKey())
            .defaultHeader(HttpHeaders.CONTENT_TYPE, MediaType.APPLICATION_JSON_VALUE)
            .build();
    }

    @Override
    public RespuestaPush solicitarCobroCelular(SolicitudCobro s) {
        Map<String, Object> body = cuerpoBase(s);
        body.put("phoneNumber", s.telefono10Digitos());
        JsonNode r = post("/codi/pn", body);
        return new RespuestaPush(texto(r, "transactionId"), texto(r, "codiId"));
    }

    @Override
    public RespuestaQr generarQr(SolicitudCobro s) {
        Map<String, Object> body = cuerpoBase(s);
        body.put("generateImage", true);
        JsonNode r = post("/codi/qr", body);
        return new RespuestaQr(texto(r, "id"), texto(r, "qrString"), texto(r, "qrImage"));
    }

    @Override
    public EstadoPago consultarTransaccion(String transactionId) {
        try {
            JsonNode r = restClient.get().uri("/transaction/{id}", transactionId).retrieve().body(JsonNode.class);
            return estadoDe(desenvolver(r), transactionId);
        } catch (RestClientResponseException ex) {
            throw traducir(ex);
        }
    }

    @Override
    public List<EstadoPago> consultarPagosQr(String qrId) {
        List<EstadoPago> pagos = new ArrayList<>();
        String nextToken = null;
        int paginas = 0;
        try {
            do {
                String token = nextToken;
                JsonNode r = restClient.get()
                    .uri(u -> {
                        u.path("/transaction/codi/qr/{id}");
                        if (token != null) {
                            u.queryParam("nextToken", token);
                        }
                        return u.build(qrId);
                    })
                    .retrieve().body(JsonNode.class);
                JsonNode n = desenvolver(r);
                for (JsonNode item : n.path("items")) {
                    EstadoPago e = estadoDe(item, null);
                    // Cada item es un pago recibido por el QR; si trae status, se respeta.
                    if (e.statusOriginal() == null || e.pagado()) {
                        pagos.add(new EstadoPago(e.transactionId(), true, e.monto(), "PAID"));
                    }
                }
                nextToken = texto(n, "nextToken");
            } while (nextToken != null && ++paginas < 5);
            return pagos;
        } catch (RestClientResponseException ex) {
            if (ex.getStatusCode().value() == 404) {
                return List.of();
            }
            throw traducir(ex);
        }
    }

    /** Lee una transacción de Pey: status PENDING | PAID; monto en amount o, si no viene, amountBreakdown.base. */
    private static EstadoPago estadoDe(JsonNode n, String transactionIdPorDefecto) {
        String tx = texto(n, "transactionId");
        if (tx == null) {
            tx = texto(n, "id");
        }
        if (tx == null) {
            tx = transactionIdPorDefecto;
        }
        String status = texto(n, "status");
        BigDecimal monto = null;
        if (n.hasNonNull("amount") && n.get("amount").isNumber()) {
            monto = n.get("amount").decimalValue();
        } else if (n.path("amountBreakdown").path("base").isNumber()) {
            monto = n.path("amountBreakdown").get("base").decimalValue();
        }
        return new EstadoPago(tx, "PAID".equalsIgnoreCase(status), monto, status);
    }

    @Override
    public boolean esSimulada() {
        return false;
    }

    private Map<String, Object> cuerpoBase(SolicitudCobro s) {
        Map<String, Object> body = new LinkedHashMap<>();
        body.put("amount", s.monto());
        if (s.concepto() != null && !s.concepto().isBlank()) {
            String c = s.concepto().strip();
            body.put("concept", c.length() > MAX_CONCEPTO ? c.substring(0, MAX_CONCEPTO) : c);
        }
        body.put("expiration", Math.max(PeyProperties.EXPIRACION_MINIMA, s.expiracionSegundos()));
        if (s.numRef() != null && s.numRef().matches("[0-9]{1,7}")) {
            body.put("numRef", s.numRef());
        }
        if (props.bankAccountId() != null && !props.bankAccountId().isBlank()) {
            body.put("bankAccountId", props.bankAccountId());
        }
        if (s.metadata() != null && !s.metadata().isEmpty()) {
            body.put("metadata", s.metadata());
        }
        return body;
    }

    private JsonNode post(String uri, Map<String, Object> body) {
        try {
            JsonNode r = restClient.post().uri(uri).body(body).retrieve().body(JsonNode.class);
            log.info("Pey {} OK", uri);
            return desenvolver(r);
        } catch (RestClientResponseException ex) {
            throw traducir(ex);
        }
    }

    /** Por si alguna respuesta viene envuelta en {"data": {...}}; la doc de Pey muestra el objeto plano. */
    private static JsonNode desenvolver(JsonNode r) {
        if (r == null) {
            throw new PeyApiException("EMPTY_RESPONSE", "Pey respondió sin cuerpo", null);
        }
        return r.has("data") && r.get("data").isObject() ? r.get("data") : r;
    }

    private PeyApiException traducir(RestClientResponseException ex) {
        String tipo = "HTTP_" + ex.getStatusCode().value();
        String mensaje = ex.getMessage();
        try {
            JsonNode err = objectMapper.readTree(ex.getResponseBodyAsString()).path("error");
            if (err.hasNonNull("type")) {
                tipo = err.get("type").asText();
            }
            if (err.hasNonNull("message")) {
                mensaje = err.get("message").asText();
            }
        } catch (Exception ignorada) {
            // cuerpo no JSON: se conserva el mensaje HTTP
        }
        log.error("Pey respondió error {}: {}", tipo, mensaje);
        return new PeyApiException(tipo, mensaje, ex);
    }

    private static String texto(JsonNode n, String campo) {
        return n != null && n.hasNonNull(campo) ? n.get(campo).asText() : null;
    }
}
