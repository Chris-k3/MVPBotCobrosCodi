package com.dentalbot.service;

import com.dentalbot.domain.entity.Especialista;
import com.dentalbot.domain.entity.Transaccion;
import com.dentalbot.domain.enums.EstadoTransaccion;
import com.dentalbot.domain.enums.MetodoPago;
import com.dentalbot.domain.enums.TipoMovimiento;
import com.dentalbot.domain.repository.EspecialistaRepository;
import com.dentalbot.domain.repository.TransaccionRepository;
import com.dentalbot.dto.finanzas.CorteCajaDTO;
import com.dentalbot.dto.finanzas.ResultadoPreRegistroDTO;
import com.dentalbot.dto.gemini.ExtraccionFinancieraDTO;
import com.dentalbot.dto.gemini.ExtraccionFinancieraDTO.ItemMovimientoDTO;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Captor;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.LocalTime;
import java.util.List;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * Suite de pruebas unitarias puras para {@link FinanzasDomainService}.
 * <p>
 * Verifica la precisión de cálculos monetarios con {@link BigDecimal},
 * descuentos de laboratorio condicionales, confirmación de lotes e integridad del corte de caja.
 */
@ExtendWith(MockitoExtension.class)
class FinanzasDomainServiceTest {

    @Mock
    private TransaccionRepository transaccionRepository;

    @Mock
    private EspecialistaRepository especialistaRepository;

    @InjectMocks
    private FinanzasDomainService finanzasDomainService;

    @Captor
    private ArgumentCaptor<List<Transaccion>> transaccionesCaptor;

    private static final Long CLINICA_ID = 1L;
    private static final String TELEFONO_AUTOR = "5215512345678";

    @Test
    @DisplayName("Test 1: Ingreso con descuento de laboratorio (40%) calcula comisión sobre base neta ($640.00)")
    void test1_ingresoConDescuentoLaboratorio_calculaComisionCorrecta() {
        // Arrange
        Especialista especialista = new Especialista();
        especialista.setId(10L);
        especialista.setClinicaId(CLINICA_ID);
        especialista.setNombre("Dra. Laura Morales");
        especialista.setAliasBusqueda("laura");
        especialista.setEspecialidad("Endodoncia");
        especialista.setPorcentajeComision(new BigDecimal("40.00"));
        especialista.setDescuentaLaboratorio(true);
        especialista.setActivo(true);

        when(especialistaRepository.findByClinicaIdAndActivoTrue(CLINICA_ID))
                .thenReturn(List.of(especialista));

        ItemMovimientoDTO item = new ItemMovimientoDTO(
                TipoMovimiento.INGRESO,
                "Endodoncia molar",
                "Juan Perez",
                "Dra. Laura Morales",
                new BigDecimal("2000.00"),
                new BigDecimal("400.00"),
                MetodoPago.EFECTIVO
        );
        ExtraccionFinancieraDTO extraccion = new ExtraccionFinancieraDTO(List.of(item));

        // Act
        ResultadoPreRegistroDTO resultado = finanzasDomainService.crearLotePendiente(CLINICA_ID, TELEFONO_AUTOR, extraccion);

        // Assert
        assertNotNull(resultado);
        assertNotNull(resultado.loteConfirmacionId());
        assertEquals(1, resultado.cantidadMovimientos());

        verify(transaccionRepository).saveAll(transaccionesCaptor.capture());
        List<Transaccion> guardadas = transaccionesCaptor.getValue();
        assertEquals(1, guardadas.size());

        Transaccion tx = guardadas.get(0);
        assertEquals(0, new BigDecimal("2000.00").compareTo(tx.getMontoBruto()));
        assertEquals(0, new BigDecimal("400.00").compareTo(tx.getCostoLaboratorio()));
        // Base = 2000.00 - 400.00 = 1600.00; Comisión = 1600.00 * 40% = 640.00
        assertEquals(new BigDecimal("640.00"), tx.getComisionCalculada());
        assertEquals(2, tx.getComisionCalculada().scale());
        assertEquals(EstadoTransaccion.PENDIENTE, tx.getEstado());
        assertEquals(10L, tx.getEspecialistaId());
        assertEquals(resultado.loteConfirmacionId(), tx.getLoteConfirmacionId());
    }

    @Test
    @DisplayName("Test 2: Ingreso sin descuento de laboratorio (50%) calcula comisión sobre monto bruto ($1,000.00)")
    void test2_ingresoSinDescuentoLaboratorio_calculaComisionSobreBruto() {
        // Arrange
        Especialista especialista = new Especialista();
        especialista.setId(20L);
        especialista.setClinicaId(CLINICA_ID);
        especialista.setNombre("Dr. Carlos Ortiz");
        especialista.setAliasBusqueda("carlos");
        especialista.setEspecialidad("Ortodoncia");
        especialista.setPorcentajeComision(new BigDecimal("50.00"));
        especialista.setDescuentaLaboratorio(false);
        especialista.setActivo(true);

        when(especialistaRepository.findByClinicaIdAndActivoTrue(CLINICA_ID))
                .thenReturn(List.of(especialista));

        ItemMovimientoDTO item = new ItemMovimientoDTO(
                TipoMovimiento.INGRESO,
                "Alineadores",
                "Maria Lopez",
                "Dr. Carlos Ortiz",
                new BigDecimal("2000.00"),
                new BigDecimal("400.00"),
                MetodoPago.TRANSFERENCIA
        );
        ExtraccionFinancieraDTO extraccion = new ExtraccionFinancieraDTO(List.of(item));

        // Act
        ResultadoPreRegistroDTO resultado = finanzasDomainService.crearLotePendiente(CLINICA_ID, TELEFONO_AUTOR, extraccion);

        // Assert
        assertNotNull(resultado);
        verify(transaccionRepository).saveAll(transaccionesCaptor.capture());
        List<Transaccion> guardadas = transaccionesCaptor.getValue();
        assertEquals(1, guardadas.size());

        Transaccion tx = guardadas.get(0);
        assertEquals(0, new BigDecimal("2000.00").compareTo(tx.getMontoBruto()));
        assertEquals(0, new BigDecimal("400.00").compareTo(tx.getCostoLaboratorio()));
        // Base = 2000.00 (sin descontar laboratorio); Comisión = 2000.00 * 50% = 1000.00
        assertEquals(new BigDecimal("1000.00"), tx.getComisionCalculada());
        assertEquals(2, tx.getComisionCalculada().scale());
        assertEquals(EstadoTransaccion.PENDIENTE, tx.getEstado());
        assertEquals(20L, tx.getEspecialistaId());
    }

    @Test
    @DisplayName("Test 3: Egreso de insumos genera comisión $0.00")
    void test3_egresoInsumos_generaComisionCero() {
        // Arrange
        when(especialistaRepository.findByClinicaIdAndActivoTrue(CLINICA_ID))
                .thenReturn(List.of());

        ItemMovimientoDTO item = new ItemMovimientoDTO(
                TipoMovimiento.EGRESO,
                "Material dental",
                "Dental Depot",
                null,
                new BigDecimal("500.00"),
                BigDecimal.ZERO,
                MetodoPago.EFECTIVO
        );
        ExtraccionFinancieraDTO extraccion = new ExtraccionFinancieraDTO(List.of(item));

        // Act
        ResultadoPreRegistroDTO resultado = finanzasDomainService.crearLotePendiente(CLINICA_ID, TELEFONO_AUTOR, extraccion);

        // Assert
        assertNotNull(resultado);
        verify(transaccionRepository).saveAll(transaccionesCaptor.capture());
        List<Transaccion> guardadas = transaccionesCaptor.getValue();
        assertEquals(1, guardadas.size());

        Transaccion tx = guardadas.get(0);
        assertEquals(0, new BigDecimal("500.00").compareTo(tx.getMontoBruto()));
        assertEquals(new BigDecimal("0.00"), tx.getComisionCalculada());
        assertNull(tx.getEspecialistaId());
        assertEquals(TipoMovimiento.EGRESO, tx.getTipo());
        assertEquals(EstadoTransaccion.PENDIENTE, tx.getEstado());
    }

    @Test
    @DisplayName("Test 4: Confirmación de lote cambia estado de PENDIENTE a CONFIRMADO en todas las transacciones del UUID")
    void test4_confirmarLote_cambiaEstadoAPendienteAConfirmado() {
        // Arrange
        UUID loteId = UUID.randomUUID();

        Transaccion tx1 = new Transaccion();
        tx1.setId(101L);
        tx1.setClinicaId(CLINICA_ID);
        tx1.setLoteConfirmacionId(loteId);
        tx1.setEstado(EstadoTransaccion.PENDIENTE);
        tx1.setMontoBruto(new BigDecimal("1200.00"));

        Transaccion tx2 = new Transaccion();
        tx2.setId(102L);
        tx2.setClinicaId(CLINICA_ID);
        tx2.setLoteConfirmacionId(loteId);
        tx2.setEstado(EstadoTransaccion.PENDIENTE);
        tx2.setMontoBruto(new BigDecimal("800.00"));

        when(transaccionRepository.findByLoteConfirmacionIdAndClinicaIdAndEstado(loteId, CLINICA_ID, EstadoTransaccion.PENDIENTE))
                .thenReturn(List.of(tx1, tx2));

        // Act
        int afectadas = finanzasDomainService.confirmarLote(loteId, CLINICA_ID);

        // Assert
        assertEquals(2, afectadas);
        assertEquals(EstadoTransaccion.CONFIRMADO, tx1.getEstado());
        assertEquals(EstadoTransaccion.CONFIRMADO, tx2.getEstado());
        verify(transaccionRepository).saveAll(List.of(tx1, tx2));
    }

    @Test
    @DisplayName("Test 5: Corte de caja cuadra efectivo, transferencia, tarjeta, egresos, comisiones y utilidad neta")
    void test5_calcularCorteDelDia_cuadraTotalesYUtilidadNeta() {
        // Arrange
        LocalDate fecha = LocalDate.of(2026, 10, 14);

        // tx1: Ingreso Efectivo $1,500.00, Comisión $300.00
        Transaccion tx1 = new Transaccion();
        tx1.setTipo(TipoMovimiento.INGRESO);
        tx1.setMetodoPago(MetodoPago.EFECTIVO);
        tx1.setMontoBruto(new BigDecimal("1500.00"));
        tx1.setComisionCalculada(new BigDecimal("300.00"));
        tx1.setEstado(EstadoTransaccion.CONFIRMADO);

        // tx2: Ingreso Transferencia $2,500.00, Comisión $500.00
        Transaccion tx2 = new Transaccion();
        tx2.setTipo(TipoMovimiento.INGRESO);
        tx2.setMetodoPago(MetodoPago.TRANSFERENCIA);
        tx2.setMontoBruto(new BigDecimal("2500.00"));
        tx2.setComisionCalculada(new BigDecimal("500.00"));
        tx2.setEstado(EstadoTransaccion.CONFIRMADO);

        // tx3: Ingreso Tarjeta $1,000.00, Comisión $200.00
        Transaccion tx3 = new Transaccion();
        tx3.setTipo(TipoMovimiento.INGRESO);
        tx3.setMetodoPago(MetodoPago.TARJETA);
        tx3.setMontoBruto(new BigDecimal("1000.00"));
        tx3.setComisionCalculada(new BigDecimal("200.00"));
        tx3.setEstado(EstadoTransaccion.CONFIRMADO);

        // tx4: Egreso Insumos $800.00 (sin comisión)
        Transaccion tx4 = new Transaccion();
        tx4.setTipo(TipoMovimiento.EGRESO);
        tx4.setMetodoPago(MetodoPago.EFECTIVO);
        tx4.setMontoBruto(new BigDecimal("800.00"));
        tx4.setComisionCalculada(BigDecimal.ZERO);
        tx4.setEstado(EstadoTransaccion.CONFIRMADO);

        when(transaccionRepository.findByClinicaIdAndEstadoAndCreadoEnBetween(
                eq(CLINICA_ID), eq(EstadoTransaccion.CONFIRMADO), any(LocalDateTime.class), any(LocalDateTime.class)))
                .thenReturn(List.of(tx1, tx2, tx3, tx4));
        ArgumentCaptor<LocalDateTime> inicioCaptor = ArgumentCaptor.forClass(LocalDateTime.class);
        ArgumentCaptor<LocalDateTime> finCaptor = ArgumentCaptor.forClass(LocalDateTime.class);

        // Act
        CorteCajaDTO corte = finanzasDomainService.calcularCorteDelDia(CLINICA_ID, fecha);

        // Assert
        assertNotNull(corte);
        assertEquals(fecha, corte.fecha());

        // Verificación de métodos de pago
        assertEquals(0, new BigDecimal("1500.00").compareTo(corte.ingresosEfectivo()));
        assertEquals(0, new BigDecimal("2500.00").compareTo(corte.ingresosTransferencia()));
        assertEquals(0, new BigDecimal("1000.00").compareTo(corte.ingresosTarjeta()));

        // Total Ingresos = 1500 + 2500 + 1000 = 5000.00
        assertEquals(0, new BigDecimal("5000.00").compareTo(corte.totalIngresos()));

        // Total Egresos = 800.00
        assertEquals(0, new BigDecimal("800.00").compareTo(corte.totalEgresos()));

        // Total Comisiones = 300 + 500 + 200 = 1000.00
        assertEquals(0, new BigDecimal("1000.00").compareTo(corte.totalComisiones()));

        // Utilidad Neta = 5000.00 - 800.00 - 1000.00 = 3200.00
        assertEquals(0, new BigDecimal("3200.00").compareTo(corte.utilidadNetaClinica()));

        assertEquals(2, corte.utilidadNetaClinica().scale());

        // Rango del día: [00:00, 23:59:59.999999999] filtrado por clínica y estado CONFIRMADO
        verify(transaccionRepository).findByClinicaIdAndEstadoAndCreadoEnBetween(
                eq(CLINICA_ID), eq(EstadoTransaccion.CONFIRMADO), inicioCaptor.capture(), finCaptor.capture());
        assertEquals(fecha.atStartOfDay(), inicioCaptor.getValue());
        assertEquals(fecha.atTime(LocalTime.MAX), finCaptor.getValue());

        // Verificación de reporte formateado para WhatsApp
        assertNotNull(corte.reporteFormateadoWhatsApp());
        assertTrue(corte.reporteFormateadoWhatsApp().contains("3,200.00"));
    }
}
