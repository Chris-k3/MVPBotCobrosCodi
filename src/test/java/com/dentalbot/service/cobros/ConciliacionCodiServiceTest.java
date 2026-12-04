package com.dentalbot.service.cobros;

import com.dentalbot.config.PeyProperties;
import com.dentalbot.domain.entity.CobroCodi;
import com.dentalbot.domain.enums.EstadoCobro;
import com.dentalbot.domain.repository.CobroCodiRepository;
import com.dentalbot.domain.repository.WebhookPeyProcesadoRepository;
import com.dentalbot.service.cobros.ConciliacionCodiService.ResultadoWebhook;
import com.dentalbot.service.cobros.PagoCodiService.PagoRegistrado;
import com.dentalbot.service.pey.PasarelaCodi;
import com.dentalbot.service.pey.PasarelaCodi.EstadoPago;
import com.dentalbot.service.pey.StandardWebhookVerifier;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneId;
import java.util.Base64;
import java.util.List;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.Mockito.lenient;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class ConciliacionCodiServiceTest {

    private static final String SECRETO = "whsec_" + Base64.getEncoder()
        .encodeToString("secreto-de-prueba-para-webhooks".getBytes(StandardCharsets.UTF_8));
    private static final Instant AHORA = Instant.parse("2026-12-05T18:00:00Z");
    private static final String TS = String.valueOf(AHORA.getEpochSecond());

    @Mock PagoCodiService pagoService;
    @Mock CobroCodiService cobroService;
    @Mock NotificadorCobrosService notificador;
    @Mock CobroCodiRepository cobroRepository;
    @Mock WebhookPeyProcesadoRepository webhookRepository;
    @Mock PasarelaCodi pasarela;

    ConciliacionCodiService service;
    StandardWebhookVerifier firmador;
    Clock clock = Clock.fixed(AHORA, ZoneId.of("America/Mexico_City"));
    CobroCodi cobro;

    @BeforeEach
    void setUp() {
        PeyProperties props = new PeyProperties("REAL", null, null, SECRETO, null, 600, 3, null);
        service = new ConciliacionCodiService(pagoService, cobroService, notificador, cobroRepository,
            webhookRepository, pasarela, props, new ObjectMapper(), clock);
        firmador = new StandardWebhookVerifier(SECRETO, clock);
        cobro = new CobroCodi();
        cobro.setId(7L);
        cobro.setEstado(EstadoCobro.ENVIADO);
        lenient().when(cobroRepository.findById(7L)).thenReturn(Optional.of(cobro));
        lenient().when(pagoService.registrarPago(anyLong(), any(), any()))
            .thenReturn(Optional.of(mock(PagoRegistrado.class)));
    }

    private ResultadoWebhook enviar(String id, String body) {
        return service.procesarWebhook(id, TS, firmador.firmaV1(id, TS, body), body);
    }

    @Test
    @DisplayName("codi.pn.payment_received (formato de la doc de Pey) con externalMetadata.cobroId: confirma y registra")
    void webhookValidoRegistraPago() {
        String body = "{\"amount\":2500.00,\"apiKeyId\":\"01M3QMMR6X9CBVDY1SF3G8QBJW\",\"concept\":\"Endodoncia\","
            + "\"datePaid\":1790724798,\"numRef\":\"7\",\"transactionId\":\"tx_9\",\"type\":\"codi.pn.payment_received\","
            + "\"metadata\":{\"clabe\":\"000000000000000000\",\"trackingKey\":\"0192191042\","
            + "\"externalMetadata\":{\"cobroId\":\"7\",\"origen\":\"dentalbot\"}}}";
        when(pasarela.consultarTransaccion("tx_9"))
            .thenReturn(new EstadoPago("tx_9", true, new BigDecimal("2500.00"), "PAID"));

        assertEquals(ResultadoWebhook.PROCESADO, enviar("msg_1", body));
        verify(pagoService).registrarPago(7L, new BigDecimal("2500.00"), "tx_9");
        verify(notificador).notificarPago(any());
    }

    @Test
    @DisplayName("Si la API dice que no está pagado, no se registra aunque el payload diga PAID")
    void laApiEsLaFuenteDeVerdad() {
        String body = "{\"type\":\"codi.pn.payment_received\",\"transactionId\":\"tx_9\",\"amount\":1,"
            + "\"metadata\":{\"externalMetadata\":{\"cobroId\":\"7\"}}}";
        when(pasarela.consultarTransaccion("tx_9")).thenReturn(new EstadoPago("tx_9", false, null, "PENDING"));

        assertEquals(ResultadoWebhook.IGNORADO, enviar("msg_2", body));
        verify(pagoService, never()).registrarPago(anyLong(), any(), any());
    }

    @Test
    @DisplayName("Sin metadata, concilia por transactionId de Pey")
    void conciliaPorTransactionId() {
        String body = "{\"type\":\"codi.pn.payment_received\",\"transactionId\":\"tx_9\"}";
        when(cobroRepository.findByPeyTransactionId("tx_9")).thenReturn(Optional.of(cobro));
        when(pasarela.consultarTransaccion("tx_9")).thenReturn(new EstadoPago("tx_9", true, null, "PAID"));

        assertEquals(ResultadoWebhook.PROCESADO, enviar("msg_3", body));
        verify(pagoService).registrarPago(7L, null, "tx_9");
    }

    @Test
    @DisplayName("codi.qr.payment_received sin metadata: concilia por codiQrId (IDC del QR)")
    void conciliaQrPorCodiQrId() {
        String body = "{\"amount\":150,\"apiKeyId\":\"k\",\"codiQrId\":\"AB12CD34EF\",\"concept\":\"Pedido\","
            + "\"datePaid\":1790724818,\"numRef\":\"12345\",\"transactionId\":\"tx_qr\","
            + "\"type\":\"codi.qr.payment_received\"}";
        when(cobroRepository.findByPeyTransactionId("tx_qr")).thenReturn(Optional.empty());
        when(cobroRepository.findFirstByQrIdOrderByIdDesc("AB12CD34EF")).thenReturn(Optional.of(cobro));
        when(pasarela.consultarTransaccion("tx_qr"))
            .thenReturn(new EstadoPago("tx_qr", true, new BigDecimal("150"), "PAID"));

        assertEquals(ResultadoWebhook.PROCESADO, enviar("msg_qr", body));
        verify(pagoService).registrarPago(7L, new BigDecimal("150"), "tx_qr");
    }

    @Test
    @DisplayName("Evento que no es de pago (bank.account.updated) se ignora")
    void eventoAjenoSeIgnora() {
        String body = "{\"type\":\"bank.account.updated\",\"bankAccountId\":\"01J\",\"codiStatus\":\"ACTIVE\"}";
        assertEquals(ResultadoWebhook.IGNORADO, enviar("msg_bank", body));
        verify(pagoService, never()).registrarPago(anyLong(), any(), any());
    }

    @Test
    @DisplayName("Consulta de respaldo de un QR: si GET /transaction/codi/qr/{idc} trae un pago, se registra")
    void consultaDeRespaldoQr() {
        CobroCodi qr = new CobroCodi();
        qr.setId(9L);
        qr.setQrId("AB12CD34EF");
        when(cobroRepository.findByEstado(EstadoCobro.ENVIADO)).thenReturn(List.of(qr));
        when(pasarela.consultarPagosQr("AB12CD34EF"))
            .thenReturn(List.of(new EstadoPago("tx_q", true, new BigDecimal("0.01"), "PAID")));

        service.revisarCobrosVigentes();

        verify(pagoService).registrarPago(9L, new BigDecimal("0.01"), "tx_q");
    }

    @Test
    void firmaInvalidaSeRechaza() {
        String body = "{\"data\":{\"transactionId\":\"tx_9\",\"status\":\"PAID\"}}";
        assertEquals(ResultadoWebhook.FIRMA_INVALIDA, service.procesarWebhook("msg_4", TS, "v1,AAAA", body));
        verify(webhookRepository, never()).save(any());
    }

    @Test
    void webhookDuplicadoSeIgnora() {
        when(webhookRepository.existsById("msg_5")).thenReturn(true);
        assertEquals(ResultadoWebhook.DUPLICADO, enviar("msg_5", "{}"));
        verify(pagoService, never()).registrarPago(anyLong(), any(), any());
    }

    @Test
    @DisplayName("Consulta de respaldo: un cobro pagado sin webhook se registra; uno vencido se expira y se avisa")
    void consultaDeRespaldo() {
        CobroCodi pagado = new CobroCodi();
        pagado.setId(7L);
        pagado.setPeyTransactionId("tx_7");
        CobroCodi vencido = new CobroCodi();
        vencido.setId(8L);
        vencido.setPeyTransactionId("tx_8");
        when(cobroRepository.findByEstado(EstadoCobro.ENVIADO)).thenReturn(List.of(pagado, vencido));
        when(pasarela.consultarTransaccion("tx_7")).thenReturn(new EstadoPago("tx_7", true, null, "PAID"));
        when(pasarela.consultarTransaccion("tx_8")).thenReturn(new EstadoPago("tx_8", false, null, "PENDING"));
        when(cobroService.expirarSiVencio(8L)).thenReturn(Optional.of(vencido));

        service.revisarCobrosVigentes();

        verify(pagoService).registrarPago(7L, null, "tx_7");
        verify(notificador).notificarExpirado(vencido);
    }

    @Test
    @DisplayName("Modo REAL sin secreto configurado: se rechaza todo webhook")
    void realSinSecretoRechaza() {
        PeyProperties sinSecreto = new PeyProperties("REAL", null, null, null, null, 600, 3, null);
        ConciliacionCodiService s = new ConciliacionCodiService(pagoService, cobroService, notificador,
            cobroRepository, webhookRepository, pasarela, sinSecreto, new ObjectMapper(), clock);
        assertEquals(ResultadoWebhook.FIRMA_INVALIDA, s.procesarWebhook("m", TS, "v1,x", "{}"));
    }
}
