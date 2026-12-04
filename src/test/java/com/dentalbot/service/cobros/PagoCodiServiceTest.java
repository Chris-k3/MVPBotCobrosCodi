package com.dentalbot.service.cobros;

import com.dentalbot.domain.entity.CobroCodi;
import com.dentalbot.domain.entity.Transaccion;
import com.dentalbot.domain.enums.EstadoCobro;
import com.dentalbot.domain.repository.CobroCodiRepository;
import com.dentalbot.domain.repository.TransaccionRepository;
import com.dentalbot.service.cobros.PagoCodiService.PagoRegistrado;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.math.BigDecimal;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.lenient;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class PagoCodiServiceTest {

    @Mock CobroCodiRepository cobroRepository;
    @Mock TransaccionRepository transaccionRepository;

    PagoCodiService service;
    Transaccion tx;
    List<CobroCodi> cobrosDeTx;

    @BeforeEach
    void setUp() {
        Clock clock = Clock.fixed(Instant.parse("2026-12-05T18:00:00Z"), ZoneId.of("America/Mexico_City"));
        service = new PagoCodiService(cobroRepository, transaccionRepository, clock);
        tx = new Transaccion();
        tx.setId(100L);
        cobrosDeTx = new ArrayList<>();
        lenient().when(transaccionRepository.findById(100L)).thenReturn(Optional.of(tx));
        lenient().when(cobroRepository.findByTransaccionId(100L)).thenReturn(cobrosDeTx);
        lenient().when(cobroRepository.save(any())).thenAnswer(inv -> inv.getArgument(0));
    }

    private CobroCodi cobro(long id, String monto) {
        CobroCodi c = new CobroCodi();
        c.setId(id);
        c.setTransaccionId(100L);
        c.setMonto(new BigDecimal(monto));
        c.setEstado(EstadoCobro.ENVIADO);
        cobrosDeTx.add(c);
        lenient().when(cobroRepository.findByIdParaActualizar(id)).thenReturn(Optional.of(c));
        return c;
    }

    @Test
    @DisplayName("Pago completo: devenga toda la comisión (endodoncia $2,500 al 50% = $1,250)")
    void pagoCompletoDevengaTodaLaComision() {
        tx.setMontoBruto(new BigDecimal("2500.00"));
        tx.setComisionCalculada(new BigDecimal("1250.00"));
        cobro(1, "2500.00");

        PagoRegistrado p = service.registrarPago(1L, null, "tx_1").orElseThrow();

        assertEquals(new BigDecimal("1250.00"), p.comisionDevengada());
        assertEquals(EstadoCobro.PAGADO, p.cobro().getEstado());
        assertEquals("tx_1", p.cobro().getPeyTransactionId());
        assertTrue(p.liquidado());
    }

    @Test
    @DisplayName("Parcialidades: anticipo de $1,000 y saldo de $4,000 sobre $5,000 con comisión $2,000")
    void parcialidadesDevenganProporcional() {
        tx.setMontoBruto(new BigDecimal("5000.00"));
        tx.setComisionCalculada(new BigDecimal("2000.00"));
        cobro(1, "1000.00");
        cobro(2, "4000.00");

        PagoRegistrado anticipo = service.registrarPago(1L, null, null).orElseThrow();
        assertEquals(new BigDecimal("400.00"), anticipo.comisionDevengada());
        assertEquals(new BigDecimal("4000.00"), anticipo.saldoRestante());

        PagoRegistrado saldo = service.registrarPago(2L, null, null).orElseThrow();
        assertEquals(new BigDecimal("1600.00"), saldo.comisionDevengada());
        assertTrue(saldo.liquidado());
    }

    @Test
    @DisplayName("Tres pagos iguales de $100: la suma de comisiones da exactamente la comisión total (sin centavos perdidos)")
    void residuoDeRedondeoLoAbsorbeElPagoQueLiquida() {
        tx.setMontoBruto(new BigDecimal("300.00"));
        tx.setComisionCalculada(new BigDecimal("100.00"));
        cobro(1, "100.00");
        cobro(2, "100.00");
        cobro(3, "100.00");

        BigDecimal c1 = service.registrarPago(1L, null, null).orElseThrow().comisionDevengada();
        BigDecimal c2 = service.registrarPago(2L, null, null).orElseThrow().comisionDevengada();
        BigDecimal c3 = service.registrarPago(3L, null, null).orElseThrow().comisionDevengada();

        assertEquals(new BigDecimal("33.33"), c1);
        assertEquals(new BigDecimal("33.33"), c2);
        assertEquals(new BigDecimal("33.34"), c3);
        assertEquals(new BigDecimal("100.00"), c1.add(c2).add(c3));
    }

    @Test
    @DisplayName("Idempotencia: un segundo aviso del mismo pago no hace nada")
    void pagoDuplicadoSeIgnora() {
        tx.setMontoBruto(new BigDecimal("2500.00"));
        tx.setComisionCalculada(new BigDecimal("1250.00"));
        CobroCodi c = cobro(1, "2500.00");
        c.setEstado(EstadoCobro.PAGADO);

        assertTrue(service.registrarPago(1L, null, null).isEmpty());
        verify(cobroRepository, never()).save(any());
    }

    @Test
    @DisplayName("Se usa el monto que reporta Pey cuando viene")
    void usaMontoReportado() {
        tx.setMontoBruto(new BigDecimal("0.01"));
        tx.setComisionCalculada(BigDecimal.ZERO);
        cobro(1, "0.01");

        PagoRegistrado p = service.registrarPago(1L, new BigDecimal("0.01"), null).orElseThrow();

        assertEquals(new BigDecimal("0.01"), p.cobro().getMontoPagado());
        assertEquals(new BigDecimal("0.00"), p.comisionDevengada());
    }

    @Test
    void cobroInexistenteDevuelveVacio() {
        when(cobroRepository.findByIdParaActualizar(99L)).thenReturn(Optional.empty());
        assertTrue(service.registrarPago(99L, null, null).isEmpty());
    }
}
