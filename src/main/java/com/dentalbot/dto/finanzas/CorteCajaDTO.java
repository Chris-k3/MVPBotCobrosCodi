package com.dentalbot.dto.finanzas;

import java.math.BigDecimal;
import java.time.LocalDate;

public record CorteCajaDTO(
    LocalDate fecha,
    BigDecimal ingresosEfectivo,
    BigDecimal ingresosTransferencia,
    BigDecimal ingresosTarjeta,
    BigDecimal totalIngresos,
    BigDecimal totalEgresos,
    BigDecimal totalComisiones,
    BigDecimal utilidadNetaClinica,
    String reporteFormateadoWhatsApp
) {}
