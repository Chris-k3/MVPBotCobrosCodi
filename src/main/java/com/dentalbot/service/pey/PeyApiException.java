package com.dentalbot.service.pey;

/** Error devuelto por la API de Pey (body {@code error.type}, {@code error.message}). */
public class PeyApiException extends RuntimeException {

    private final String tipo;

    public PeyApiException(String tipo, String mensaje, Throwable causa) {
        super(mensaje, causa);
        this.tipo = tipo;
    }

    public String getTipo() {
        return tipo;
    }
}
