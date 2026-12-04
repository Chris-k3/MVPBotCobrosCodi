package com.dentalbot.dto.finanzas;

import java.util.UUID;

public record ResultadoPreRegistroDTO(
    UUID loteConfirmacionId,
    int cantidadMovimientos,
    String mensajeResumenWhatsApp
) {}
