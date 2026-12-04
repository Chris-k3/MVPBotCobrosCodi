package com.dentalbot.service.pey;

import com.dentalbot.config.PeyProperties;
import com.dentalbot.service.pey.PasarelaCodi.EstadoPago;
import com.dentalbot.service.pey.PasarelaCodi.RespuestaPush;
import com.dentalbot.service.pey.PasarelaCodi.RespuestaQr;
import com.dentalbot.service.pey.PasarelaCodi.SolicitudCobro;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpMethod;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.test.web.client.MockRestServiceServer;
import org.springframework.web.client.RestClient;

import java.math.BigDecimal;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.content;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.header;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.method;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.requestTo;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withStatus;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withSuccess;

/** Verifica que las llamadas coinciden con la doc de Pey (https://docs.pey.mx/docs/api/codi-api/). */
class PeyHttpGatewayTest {

    MockRestServiceServer server;
    PeyHttpGateway gateway;

    @BeforeEach
    void setUp() {
        RestClient.Builder builder = RestClient.builder();
        server = MockRestServiceServer.bindTo(builder).build();
        PeyProperties props = new PeyProperties("REAL", "https://api.pey.mx", "llave-de-prueba", null, null, 600, 3, null);
        gateway = new PeyHttpGateway(builder, props, new ObjectMapper());
    }

    private SolicitudCobro solicitud(String concepto) {
        return new SolicitudCobro(new BigDecimal("0.01"), "5527145382", concepto, 600, "23456",
            Map.of("cobroId", "7"));
    }

    @Test
    @DisplayName("POST /codi/pn con Bearer, amount, phoneNumber, concept, expiration, numRef y metadata")
    void push() {
        server.expect(requestTo("https://api.pey.mx/codi/pn"))
            .andExpect(method(HttpMethod.POST))
            .andExpect(header("Authorization", "Bearer llave-de-prueba"))
            .andExpect(content().json("{\"amount\":0.01,\"phoneNumber\":\"5527145382\",\"concept\":\"Pedido #23456\","
                + "\"expiration\":600,\"numRef\":\"23456\",\"metadata\":{\"cobroId\":\"7\"}}", true))
            .andRespond(withSuccess("{\"transactionId\":\"01J5KXYZ1234567890ABCD\",\"codiId\":\"12345678901234567890\"}",
                MediaType.APPLICATION_JSON));

        RespuestaPush r = gateway.solicitarCobroCelular(solicitud("Pedido #23456"));

        assertEquals("01J5KXYZ1234567890ABCD", r.transactionId());
        assertEquals("12345678901234567890", r.codiId());
        server.verify();
    }

    @Test
    @DisplayName("POST /codi/qr responde 201 {id, qrString, qrImage}; concept se recorta a 40")
    void qr() {
        String largo = "Endodoncia molar superior - Juan Pérez López García";
        server.expect(requestTo("https://api.pey.mx/codi/qr"))
            .andExpect(method(HttpMethod.POST))
            .andExpect(content().json("{\"amount\":0.01,\"concept\":\"" + largo.substring(0, 40) + "\","
                + "\"expiration\":600,\"numRef\":\"23456\",\"generateImage\":true}"))
            .andRespond(withStatus(HttpStatus.CREATED).contentType(MediaType.APPLICATION_JSON)
                .body("{\"id\":\"AB12CD34EF\",\"qrString\":\"{...}\",\"qrImage\":\"iVBORw0KGgo=\"}"));

        RespuestaQr r = gateway.generarQr(solicitud(largo));

        assertEquals("AB12CD34EF", r.qrId());
        assertEquals("iVBORw0KGgo=", r.qrImagePngBase64());
        server.verify();
    }

    @Test
    @DisplayName("GET /transaction/{id}: PAID y monto desde amountBreakdown.base si no viene amount")
    void consultaTransaccion() {
        server.expect(requestTo("https://api.pey.mx/transaction/tx_1"))
            .andRespond(withSuccess("{\"id\":\"tx_1\",\"status\":\"PAID\",\"paymentMethod\":\"CODI\","
                + "\"payableType\":\"API_CODI_PN\",\"amountBreakdown\":{\"base\":0.01,\"tip\":0,\"fee\":0}}",
                MediaType.APPLICATION_JSON));

        EstadoPago e = gateway.consultarTransaccion("tx_1");

        assertTrue(e.pagado());
        assertEquals(new BigDecimal("0.01"), e.monto());
    }

    @Test
    @DisplayName("GET /transaction/codi/qr/{idc}: items vacíos = sin pago")
    void pagosQr() {
        server.expect(requestTo("https://api.pey.mx/transaction/codi/qr/AB12CD34EF"))
            .andRespond(withSuccess("{\"items\":[],\"nextToken\":null}", MediaType.APPLICATION_JSON));
        assertTrue(gateway.consultarPagosQr("AB12CD34EF").isEmpty());

        server.reset();
        server.expect(requestTo("https://api.pey.mx/transaction/codi/qr/AB12CD34EF"))
            .andRespond(withSuccess("{\"items\":[{\"id\":\"tx_q\",\"status\":\"PAID\",\"amount\":150}],\"nextToken\":null}",
                MediaType.APPLICATION_JSON));
        List<EstadoPago> pagos = gateway.consultarPagosQr("AB12CD34EF");
        assertEquals(1, pagos.size());
        assertEquals("tx_q", pagos.get(0).transactionId());
    }

    @Test
    @DisplayName("Error de Pey {error:{type,message,requestId}} se traduce a PeyApiException con el type")
    void errorDePey() {
        server.expect(requestTo("https://api.pey.mx/codi/pn"))
            .andRespond(withStatus(HttpStatus.BAD_REQUEST).contentType(MediaType.APPLICATION_JSON)
                .body("{\"error\":{\"message\":\"API key does not have CoDi enabled\",\"type\":\"INVALID_STATE\","
                    + "\"requestId\":\"r1\"}}"));

        PeyApiException ex = assertThrows(PeyApiException.class, () -> gateway.solicitarCobroCelular(solicitud("x")));
        assertEquals("INVALID_STATE", ex.getTipo());
        assertFalse(ex.getMessage().isBlank());
    }
}
