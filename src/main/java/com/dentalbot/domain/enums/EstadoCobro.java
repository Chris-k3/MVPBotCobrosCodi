package com.dentalbot.domain.enums;

/**
 * Ciclo de vida de una solicitud de cobro CoDi.
 * BORRADOR → (doctor pulsa "Cobrar") → ENVIADO → PAGADO
 *                                        ↘ EXPIRADO → (reenviar) → REEMPLAZADO
 *                                        ↘ FALLIDO (Pey rechazó la solicitud)
 * BORRADOR → CANCELADO (doctor descarta el lote)
 */
public enum EstadoCobro {
    BORRADOR,
    ENVIADO,
    PAGADO,
    EXPIRADO,
    FALLIDO,
    REEMPLAZADO,
    CANCELADO
}
