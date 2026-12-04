package com.dentalbot.dto.cobros;

import com.dentalbot.domain.enums.MetodoPago;
import com.dentalbot.domain.enums.TipoMovimiento;
import com.dentalbot.dto.gemini.ExtraccionFinancieraDTO;
import com.dentalbot.dto.gemini.ExtraccionFinancieraDTO.ItemMovimientoDTO;

import java.math.BigDecimal;
import java.util.List;
import java.util.Locale;

/**
 * Lo que Gemini entiende de una nota de voz o texto del doctor: la intención y, si aplica, los movimientos.
 * Gemini solo extrae; nunca calcula comisiones ni totales.
 */
public record InterpretacionMensajeDTO(
    String intencion,
    String paciente,
    BigDecimal monto,
    String telefonoPaciente,
    List<ItemCobroDTO> movimientos
) {

    public enum Intencion {
        /** Registrar movimientos ya cobrados (efectivo, tarjeta, transferencia) o egresos: flujo original. */
        REGISTRAR,
        /** "Consulta finalizada de Juan Pérez, endodoncia $2,500, cóbrale": cobro CoDi. */
        COBRAR,
        /** "Cóbrale el resto / otros $1,000 a Juan Pérez": parcialidad sobre un tratamiento existente. */
        COBRAR_SALDO,
        /** "Reenvíale el cobro a Juan Pérez". */
        REENVIAR,
        CORTE,
        COMISIONES,
        PENDIENTES,
        /** "¿Cuánto llevo hoy?" */
        CUANTO_LLEVO,
        DESCONOCIDA
    }

    public Intencion intencionEnum() {
        if (intencion == null) {
            return movimientos == null || movimientos.isEmpty() ? Intencion.DESCONOCIDA : Intencion.REGISTRAR;
        }
        try {
            return Intencion.valueOf(intencion.trim().toUpperCase(Locale.ROOT));
        } catch (IllegalArgumentException ex) {
            return Intencion.DESCONOCIDA;
        }
    }

    public List<ItemCobroDTO> movimientosSeguros() {
        return movimientos == null ? List.of() : movimientos;
    }

    /**
     * Un movimiento extraído. Además de los campos del flujo original trae el teléfono del paciente y,
     * para anticipos o parcialidades, cuánto cobrar ahora ({@code montoACobrar}; null = todo).
     */
    public record ItemCobroDTO(
        TipoMovimiento tipo,
        String categoria,
        String pacienteOProveedor,
        String nombreEspecialista,
        BigDecimal montoBruto,
        BigDecimal costoLaboratorio,
        MetodoPago metodoPago,
        String telefonoPaciente,
        BigDecimal montoACobrar
    ) {
        public ItemMovimientoDTO comoMovimiento(MetodoPago forzarMetodo) {
            return new ItemMovimientoDTO(tipo, categoria, pacienteOProveedor, nombreEspecialista, montoBruto,
                costoLaboratorio, forzarMetodo != null && tipo == TipoMovimiento.INGRESO ? forzarMetodo : metodoPago);
        }
    }

    /** Convierte al DTO que entiende {@code FinanzasDomainService.crearLotePendiente}. */
    public ExtraccionFinancieraDTO comoExtraccion(MetodoPago forzarMetodoIngresos) {
        return new ExtraccionFinancieraDTO(movimientosSeguros().stream()
            .map(m -> m.comoMovimiento(forzarMetodoIngresos)).toList());
    }
}
