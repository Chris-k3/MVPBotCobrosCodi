package com.dentalbot.domain.enums;

/** Cómo se le pide el pago al paciente. */
public enum CanalCobro {
    /** Solicitud de cobro CoDi directa al celular del paciente (POST /codi/pn). */
    PUSH_CELULAR,
    /** Código QR CoDi que el doctor muestra en pantalla (POST /codi/qr). */
    QR
}
