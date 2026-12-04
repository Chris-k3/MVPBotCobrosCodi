package com.dentalbot.dto.gemini;

import com.dentalbot.domain.enums.MetodoPago;
import com.dentalbot.domain.enums.TipoMovimiento;

import java.math.BigDecimal;
import java.util.List;

public record ExtraccionFinancieraDTO(List<ItemMovimientoDTO> movimientos) {
    public record ItemMovimientoDTO(
        TipoMovimiento tipo,
        String categoria,
        String pacienteOProveedor,
        String nombreEspecialista,
        BigDecimal montoBruto,
        BigDecimal costoLaboratorio,
        MetodoPago metodoPago
    ) {}
}
