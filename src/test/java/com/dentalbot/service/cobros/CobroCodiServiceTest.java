package com.dentalbot.service.cobros;

import com.dentalbot.config.PeyProperties;
import com.dentalbot.domain.entity.CobroCodi;
import com.dentalbot.domain.entity.Transaccion;
import com.dentalbot.domain.enums.CanalCobro;
import com.dentalbot.domain.enums.EstadoCobro;
import com.dentalbot.domain.repository.CobroCodiRepository;
import com.dentalbot.domain.repository.TransaccionRepository;
import com.dentalbot.service.cobros.CobroCodiService.CobroNoDisponibleException;
import com.dentalbot.service.cobros.CobroCodiService.ResultadoEnvio;
import com.dentalbot.service.cobros.CobroCodiService.SolicitudBorrador;
import com.dentalbot.service.pey.PasarelaCodi;
import com.dentalbot.service.pey.PasarelaCodi.RespuestaPush;
import com.dentalbot.service.pey.PasarelaCodi.RespuestaQr;
import com.dentalbot.service.pey.PasarelaCodi.SolicitudCobro;
import com.dentalbot.service.pey.PeyApiException;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.math.BigDecimal;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicLong;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.lenient;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class CobroCodiServiceTest {

    private static final Long CLINICA = 1L;
    private static final ZoneId CDMX = ZoneId.of("America/Mexico_City");

    @Mock CobroCodiRepository cobroRepository;
    @Mock TransaccionRepository transaccionRepository;
    @Mock PasarelaCodi pasarela;

    CobroCodiService service;
    Clock clock = Clock.fixed(Instant.parse("2026-12-05T18:00:00Z"), CDMX);
    AtomicLong ids = new AtomicLong(10);

    @BeforeEach
    void setUp() {
        PeyProperties props = new PeyProperties("SIMULADO", null, null, null, null, 600, 3, null);
        service = new CobroCodiService(cobroRepository, transaccionRepository, pasarela, props, clock);
        lenient().when(cobroRepository.save(any())).thenAnswer(inv -> {
            CobroCodi c = inv.getArgument(0);
            if (c.getId() == null) {
                c.setId(ids.incrementAndGet());
            }
            return c;
        });
    }

    private Transaccion tx(String monto) {
        Transaccion t = new Transaccion();
        t.setId(100L);
        t.setMontoBruto(new BigDecimal(monto));
        t.setCategoria("Endodoncia");
        t.setPacienteOProveedor("Juan Pérez");
        t.setEspecialistaId(2L);
        return t;
    }

    private CobroCodi borrador(Transaccion t, String telefono, String monto) {
        return service.crearBorradores(CLINICA, UUID.randomUUID(), "5214420000000",
            List.of(new SolicitudBorrador(t, telefono, monto == null ? null : new BigDecimal(monto)))).get(0);
    }

    @Test
    @DisplayName("Borrador: concepto ≤40, teléfono a 10 dígitos, numRef = id del cobro")
    void borradorNormalizaDatosParaPey() {
        Transaccion t = tx("2500.00");
        t.setCategoria("Endodoncia de molar superior con corona provisional");
        CobroCodi c = borrador(t, "+52 1 442 123 4567", null);

        assertEquals("4421234567", c.getTelefonoPaciente());
        assertTrue(c.getConcepto().length() <= 40);
        assertEquals(String.valueOf(c.getId()), c.getNumRef());
        assertEquals(new BigDecimal("2500.00"), c.getMonto());
        assertEquals(EstadoCobro.BORRADOR, c.getEstado());
    }

    @Test
    @DisplayName("Anticipo: el borrador cobra solo montoACobrar")
    void anticipoCobraSoloUnaParte() {
        CobroCodi c = borrador(tx("5000.00"), "4421234567", "1000");
        assertEquals(new BigDecimal("1000.00"), c.getMonto());
    }

    @Test
    @DisplayName("Con teléfono: push CoDi al celular con metadata para conciliar")
    void envioPushAlCelular() {
        CobroCodi c = borrador(tx("2500.00"), "4421234567", null);
        when(pasarela.solicitarCobroCelular(any())).thenReturn(new RespuestaPush("tx_1", "12345678901234567890"));

        ResultadoEnvio r = service.enviar(c, null);

        ArgumentCaptor<SolicitudCobro> cap = ArgumentCaptor.forClass(SolicitudCobro.class);
        verify(pasarela).solicitarCobroCelular(cap.capture());
        assertEquals(String.valueOf(c.getId()), cap.getValue().metadata().get("cobroId"));
        assertEquals(600, cap.getValue().expiracionSegundos());
        assertTrue(r.enviado());
        assertEquals(CanalCobro.PUSH_CELULAR, r.cobro().getCanal());
        assertEquals(EstadoCobro.ENVIADO, r.cobro().getEstado());
        assertEquals("tx_1", r.cobro().getPeyTransactionId());
        assertEquals(LocalDateTime.now(clock).plusSeconds(600), r.cobro().getExpiraEn());
    }

    @Test
    @DisplayName("Si Pey rechaza el push, cae a QR y lo explica")
    void pushRechazadoCaeAQr() {
        CobroCodi c = borrador(tx("2500.00"), "4421234567", null);
        when(pasarela.solicitarCobroCelular(any())).thenThrow(new PeyApiException("INVALID_PARAMETER", "x", null));
        when(pasarela.generarQr(any())).thenReturn(new RespuestaQr("qr_1", "codi://qr", "iVBORw0KGgo="));

        ResultadoEnvio r = service.enviar(c, null);

        assertTrue(r.enviado());
        assertEquals(CanalCobro.QR, r.cobro().getCanal());
        assertEquals("iVBORw0KGgo=", r.qrPngBase64());
        assertTrue(r.detalle().contains("INVALID_PARAMETER"));
    }

    @Test
    @DisplayName("Sin teléfono: QR directo; si también falla, el cobro queda FALLIDO")
    void sinTelefonoUsaQrYFallaSiPeyRechaza() {
        CobroCodi c = borrador(tx("2500.00"), null, null);
        when(pasarela.generarQr(any())).thenThrow(new PeyApiException("INVALID_STATE", "cuenta inactiva", null));

        ResultadoEnvio r = service.enviar(c, null);

        verify(pasarela, never()).solicitarCobroCelular(any());
        assertEquals(EstadoCobro.FALLIDO, r.cobro().getEstado());
        assertTrue(r.cobro().getErrorMensaje().startsWith("INVALID_STATE"));
    }

    @Test
    @DisplayName("Reenviar: el original queda REEMPLAZADO y el nuevo es el intento 2")
    void reenviarCobroExpirado() {
        CobroCodi original = borrador(tx("2500.00"), "4421234567", null);
        original.setEstado(EstadoCobro.EXPIRADO);
        when(cobroRepository.findByIdAndClinicaId(original.getId(), CLINICA)).thenReturn(Optional.of(original));
        when(pasarela.solicitarCobroCelular(any())).thenReturn(new RespuestaPush("tx_2", "c2"));

        ResultadoEnvio r = service.reenviar(original.getId(), CLINICA, null);

        assertEquals(EstadoCobro.REEMPLAZADO, original.getEstado());
        assertEquals(2, r.cobro().getIntento());
        assertEquals(original.getId(), r.cobro().getCobroOrigenId());
        assertEquals(EstadoCobro.ENVIADO, r.cobro().getEstado());
        assertEquals(String.valueOf(r.cobro().getId()), r.cobro().getNumRef());
    }

    @Test
    @DisplayName("Reenviar respeta el máximo de intentos y no reenvía cobros pagados")
    void reenviarTieneLimites() {
        CobroCodi agotado = borrador(tx("2500.00"), "4421234567", null);
        agotado.setEstado(EstadoCobro.EXPIRADO);
        agotado.setIntento(3);
        when(cobroRepository.findByIdAndClinicaId(agotado.getId(), CLINICA)).thenReturn(Optional.of(agotado));
        assertThrows(CobroNoDisponibleException.class, () -> service.reenviar(agotado.getId(), CLINICA, null));

        CobroCodi pagado = borrador(tx("2500.00"), "4421234567", null);
        pagado.setEstado(EstadoCobro.PAGADO);
        when(cobroRepository.findByIdAndClinicaId(pagado.getId(), CLINICA)).thenReturn(Optional.of(pagado));
        assertThrows(CobroNoDisponibleException.class, () -> service.reenviar(pagado.getId(), CLINICA, null));
    }

    @Test
    @DisplayName("Saldo por cobrar descuenta lo pagado y lo enviado vigente, no lo expirado")
    void saldoPorCobrar() {
        Transaccion t = tx("5000.00");
        CobroCodi pagado = new CobroCodi();
        pagado.setEstado(EstadoCobro.PAGADO);
        pagado.setMontoPagado(new BigDecimal("1000.00"));
        CobroCodi enviado = new CobroCodi();
        enviado.setEstado(EstadoCobro.ENVIADO);
        enviado.setMonto(new BigDecimal("1500.00"));
        CobroCodi expirado = new CobroCodi();
        expirado.setEstado(EstadoCobro.EXPIRADO);
        expirado.setMonto(new BigDecimal("9999.00"));

        assertEquals(new BigDecimal("2500.00"),
            CobroCodiService.saldoPorCobrar(t, List.of(pagado, enviado, expirado)));
    }

    @Test
    @DisplayName("\"Cóbrale el resto a Juan\": crea un cobro por el saldo con el mismo teléfono")
    void cobrarSaldo() {
        Transaccion t = tx("5000.00");
        CobroCodi anticipo = borrador(t, "4421234567", "1000");
        anticipo.setEstado(EstadoCobro.PAGADO);
        anticipo.setMontoPagado(new BigDecimal("1000.00"));
        when(cobroRepository.findByClinicaIdAndEstadoIn(any(), any())).thenReturn(List.of(anticipo));
        when(transaccionRepository.findById(100L)).thenReturn(Optional.of(t));
        when(pasarela.solicitarCobroCelular(any())).thenReturn(new RespuestaPush("tx_3", "c3"));

        ResultadoEnvio r = service.cobrarSaldo(CLINICA, "juan", null, null, "5214420000000");

        assertEquals(new BigDecimal("4000.00"), r.cobro().getMonto());
        assertEquals("4421234567", r.cobro().getTelefonoPaciente());
    }

    @Test
    @DisplayName("Expira solo cobros ENVIADOS ya vencidos")
    void expirarSiVencio() {
        CobroCodi c = borrador(tx("2500.00"), "4421234567", null);
        c.setEstado(EstadoCobro.ENVIADO);
        c.setExpiraEn(LocalDateTime.now(clock).minusMinutes(1));
        when(cobroRepository.findByIdParaActualizar(c.getId())).thenReturn(Optional.of(c));
        assertEquals(EstadoCobro.EXPIRADO, service.expirarSiVencio(c.getId()).orElseThrow().getEstado());

        CobroCodi vigente = borrador(tx("2500.00"), "4421234567", null);
        vigente.setEstado(EstadoCobro.ENVIADO);
        vigente.setExpiraEn(LocalDateTime.now(clock).plusMinutes(5));
        when(cobroRepository.findByIdParaActualizar(vigente.getId())).thenReturn(Optional.of(vigente));
        assertTrue(service.expirarSiVencio(vigente.getId()).isEmpty());
        assertNull(vigente.getPagadoEn());
    }
}
