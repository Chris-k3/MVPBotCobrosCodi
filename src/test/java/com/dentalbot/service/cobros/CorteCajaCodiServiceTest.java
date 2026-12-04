package com.dentalbot.service.cobros;

import com.dentalbot.config.PeyProperties;
import com.dentalbot.domain.entity.CobroCodi;
import com.dentalbot.domain.entity.Especialista;
import com.dentalbot.domain.entity.Transaccion;
import com.dentalbot.domain.enums.EstadoCobro;
import com.dentalbot.domain.enums.EstadoTransaccion;
import com.dentalbot.domain.enums.MetodoPago;
import com.dentalbot.domain.enums.TipoMovimiento;
import com.dentalbot.domain.repository.CobroCodiRepository;
import com.dentalbot.domain.repository.EspecialistaRepository;
import com.dentalbot.domain.repository.TransaccionRepository;
import com.dentalbot.dto.cobros.CorteCajaCodiDTO;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.math.BigDecimal;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.lenient;

@ExtendWith(MockitoExtension.class)
class CorteCajaCodiServiceTest {

    private static final Long CLINICA = 1L;

    @Mock TransaccionRepository transaccionRepository;
    @Mock CobroCodiRepository cobroRepository;
    @Mock EspecialistaRepository especialistaRepository;

    CorteCajaCodiService service;
    Clock clock = Clock.fixed(Instant.parse("2026-12-05T18:00:00Z"), ZoneId.of("America/Mexico_City"));

    @BeforeEach
    void setUp() {
        PeyProperties props = new PeyProperties("SIMULADO", null, null, null, null, 600, 3, new BigDecimal("3.50"));
        service = new CorteCajaCodiService(transaccionRepository, cobroRepository, especialistaRepository, props, clock);

        Especialista laura = new Especialista(1L, CLINICA, "Dra. Laura", "laura", "Ortodoncia",
            new BigDecimal("40.00"), true, true);
        laura.setTelefono("5214421112222");
        Especialista roberto = new Especialista(2L, CLINICA, "Dr. Roberto", "roberto", "Endodoncia",
            new BigDecimal("50.00"), false, true);
        lenient().when(especialistaRepository.findByClinicaIdAndActivoTrue(CLINICA)).thenReturn(List.of(laura, roberto));

        // Efectivo confirmado (Dra. Laura) + egreso + una transacción CODI confirmada (no debe contar aquí)
        Transaccion efectivo = tx(TipoMovimiento.INGRESO, MetodoPago.EFECTIVO, "2000.00", "640.00", 1L);
        Transaccion egreso = tx(TipoMovimiento.EGRESO, MetodoPago.EFECTIVO, "500.00", "0.00", null);
        Transaccion codiConfirmada = tx(TipoMovimiento.INGRESO, MetodoPago.CODI, "2500.00", "1250.00", 2L);
        lenient().when(transaccionRepository.findByClinicaIdAndEstadoAndCreadoEnBetween(eq(CLINICA),
            eq(EstadoTransaccion.CONFIRMADO), any(), any())).thenReturn(List.of(efectivo, egreso, codiConfirmada));

        // Pagado por CoDi hoy: Dr. Roberto $2,500 (comisión $1,250)
        CobroCodi pagado = new CobroCodi();
        pagado.setEspecialistaId(2L);
        pagado.setMontoPagado(new BigDecimal("2500.00"));
        pagado.setComisionDevengada(new BigDecimal("1250.00"));
        pagado.setSimulado(false);
        lenient().when(cobroRepository.findByClinicaIdAndEstadoAndPagadoEnBetween(eq(CLINICA), eq(EstadoCobro.PAGADO),
            any(), any())).thenReturn(List.of(pagado));

        // Pendiente: Ana López $1,500 expirado
        CobroCodi pendiente = new CobroCodi();
        pendiente.setId(9L);
        pendiente.setPaciente("Ana López");
        pendiente.setMonto(new BigDecimal("1500.00"));
        pendiente.setEstado(EstadoCobro.EXPIRADO);
        pendiente.setIntento(1);
        pendiente.setCreadoEn(LocalDateTime.now(clock));
        lenient().when(cobroRepository.findByClinicaIdAndEstadoIn(eq(CLINICA), any())).thenReturn(List.of(pendiente));
    }

    private static Transaccion tx(TipoMovimiento tipo, MetodoPago metodo, String monto, String comision, Long esp) {
        Transaccion t = new Transaccion();
        t.setTipo(tipo);
        t.setMetodoPago(metodo);
        t.setMontoBruto(new BigDecimal(monto));
        t.setComisionCalculada(new BigDecimal(comision));
        t.setEspecialistaId(esp);
        return t;
    }

    @Test
    @DisplayName("Corte: CoDi por pago recibido, comisiones por doctor, pendientes y ahorro vs terminal")
    void corteCompleto() {
        CorteCajaCodiDTO c = service.calcular(CLINICA, null);

        assertEquals(new BigDecimal("2000.00"), c.ingresosEfectivo());
        assertEquals(new BigDecimal("2500.00"), c.ingresosCodi());
        assertEquals(new BigDecimal("4500.00"), c.totalIngresos());
        assertEquals(new BigDecimal("500.00"), c.totalEgresos());
        assertEquals(new BigDecimal("1890.00"), c.totalComisiones());
        assertEquals(new BigDecimal("2110.00"), c.utilidadNetaClinica());
        assertEquals(new BigDecimal("87.50"), c.ahorroEstimadoVsTerminal());

        assertEquals(2, c.comisionesPorDoctor().size());
        assertEquals("Dr. Roberto", c.comisionesPorDoctor().get(0).nombre());
        assertEquals(new BigDecimal("1250.00"), c.comisionesPorDoctor().get(0).comision());
        assertEquals(new BigDecimal("640.00"), c.comisionesPorDoctor().get(1).comision());

        assertEquals(1, c.pendientes().size());
        assertTrue(c.reporteFormateadoWhatsApp().contains("Ahorro estimado vs terminal (3.5%): $87.50"));
        assertTrue(c.reporteFormateadoWhatsApp().contains("Por cobrar: $1,500.00"));
    }

    @Test
    @DisplayName("\"¿Cuánto llevo hoy?\" desde el WhatsApp de un doctor responde con su comisión")
    void cuantoLlevoDoctor() {
        String r = service.mensajeCuantoLlevo(CLINICA, "524421112222");
        assertTrue(r.startsWith("💰 Dra. Laura, hoy llevas *$640.00*"), r);
    }

    @Test
    @DisplayName("\"¿Cuánto llevo hoy?\" desde la recepción responde con el total de la clínica")
    void cuantoLlevoClinica() {
        String r = service.mensajeCuantoLlevo(CLINICA, "5215550000000");
        assertTrue(r.contains("Hoy llevas $4,500.00"), r);
        assertTrue(r.contains("Por cobrar: $1,500.00 en 1 cobro"), r);
    }

    @Test
    void mensajePendientesListaPacientes() {
        String r = service.mensajePendientes(CLINICA);
        assertTrue(r.contains("Ana López: $1,500.00 · expiró sin pago"), r);
    }
}
