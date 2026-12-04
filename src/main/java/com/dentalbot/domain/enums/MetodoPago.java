package com.dentalbot.domain.enums;

public enum MetodoPago {
    EFECTIVO,
    TRANSFERENCIA,
    TARJETA,
    /** Cobro digital vía CoDi (API de Pey). El ingreso cuenta en el corte cuando llega el pago, no al registrarse. */
    CODI
}
