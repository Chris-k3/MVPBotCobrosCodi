package com.dentalbot.dto.whatsapp;

public record EventoWhatsAppDTO(
    String wamid,
    String phoneNumberIdReceptor,
    String telefonoRemitente,
    TipoEvento tipoEvento,
    String mediaId,
    String mimeType,
    String textoMensaje,
    String botonPayloadId
) {
    public enum TipoEvento {
        AUDIO, IMAGEN, TEXTO, BOTON_INTERACTIVO, IGNORAR
    }
}
