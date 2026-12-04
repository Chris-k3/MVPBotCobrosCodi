package com.dentalbot.service.cobros;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.text.Normalizer;
import java.util.Locale;

/** Utilidades compartidas del módulo de cobros: dinero en BigDecimal, teléfonos y nombres. */
public final class Dinero {

    public static final int ESCALA = 2;
    public static final RoundingMode REDONDEO = RoundingMode.HALF_UP;
    public static final BigDecimal CERO = BigDecimal.ZERO.setScale(ESCALA, REDONDEO);
    private static final BigDecimal CIEN = new BigDecimal("100");
    private static final Locale MX = Locale.forLanguageTag("es-MX");

    private Dinero() {
    }

    public static BigDecimal escalar(BigDecimal v) {
        return v == null ? CERO : v.setScale(ESCALA, REDONDEO);
    }

    public static BigDecimal porcentaje(BigDecimal base, BigDecimal porcentaje) {
        return escalar(base).multiply(porcentaje).divide(CIEN, ESCALA, REDONDEO);
    }

    public static String moneda(BigDecimal v) {
        return String.format(MX, "$%,.2f", escalar(v));
    }

    /** Últimos 10 dígitos de un teléfono mexicano (formato que exige Pey en /codi/pn). Null si no hay 10. */
    public static String telefono10(String telefono) {
        if (telefono == null) {
            return null;
        }
        String digitos = telefono.replaceAll("\\D", "");
        return digitos.length() < 10 ? null : digitos.substring(digitos.length() - 10);
    }

    /** Minúsculas, sin acentos ni títulos (dr/dra), para comparar nombres dictados. */
    public static String normalizarNombre(String texto) {
        if (texto == null) {
            return "";
        }
        String s = Normalizer.normalize(texto, Normalizer.Form.NFD).replaceAll("\\p{M}", "");
        return s.toLowerCase(Locale.ROOT)
            .replaceAll("\\b(dra|dr|doctora|doctor|sr|sra|senor|senora)\\b\\.?", " ")
            .replaceAll("[^a-z0-9 ]", " ")
            .replaceAll("\\s+", " ")
            .trim();
    }

    /** True si el nombre buscado y el registrado coinciden o uno contiene al otro (ej. "juan" vs "juan perez"). */
    public static boolean mismoNombre(String buscado, String registrado) {
        String a = normalizarNombre(buscado);
        String b = normalizarNombre(registrado);
        return !a.isEmpty() && !b.isEmpty() && (a.equals(b) || b.contains(a) || a.contains(b));
    }
}
