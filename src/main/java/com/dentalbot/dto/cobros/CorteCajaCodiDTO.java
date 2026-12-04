package com.dentalbot.dto.cobros;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;

/**
 * Corte de caja del día con CoDi: ingresos por método (CoDi contado al llegar el pago),
 * comisiones por doctor, cobros pendientes y ahorro estimado frente a una terminal bancaria.
 */
public record CorteCajaCodiDTO(
    LocalDate fecha,
    BigDecimal ingresosEfectivo,
    BigDecimal ingresosTransferencia,
    BigDecimal ingresosTarjeta,
    BigDecimal ingresosCodi,
    BigDecimal totalIngresos,
    BigDecimal totalEgresos,
    BigDecimal totalComisiones,
    BigDecimal utilidadNetaClinica,
    BigDecimal ahorroEstimadoVsTerminal,
    List<ComisionDoctorDTO> comisionesPorDoctor,
    List<CobroPendienteDTO> pendientes,
    boolean incluyeSimulados,
    String reporteFormateadoWhatsApp
) {
    public record ComisionDoctorDTO(Long especialistaId, String nombre, BigDecimal cobrado, BigDecimal comision,
                                    int movimientos) {}

    public record CobroPendienteDTO(Long cobroId, String paciente, BigDecimal monto, String estado, int intento) {}

    public BigDecimal totalPendiente() {
        return pendientes.stream().map(CobroPendienteDTO::monto).reduce(BigDecimal.ZERO, BigDecimal::add);
    }
}
