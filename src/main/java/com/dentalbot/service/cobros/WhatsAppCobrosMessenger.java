package com.dentalbot.service.cobros;

import com.dentalbot.domain.entity.Clinica;
import com.dentalbot.domain.repository.ClinicaRepository;
import com.dentalbot.service.WhatsAppClientService;
import com.fasterxml.jackson.databind.JsonNode;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.core.io.ByteArrayResource;
import org.springframework.http.HttpEntity;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.stereotype.Service;
import org.springframework.util.LinkedMultiValueMap;
import org.springframework.util.MultiValueMap;
import org.springframework.web.client.RestClient;

import java.awt.Color;
import java.awt.Graphics2D;
import java.awt.RenderingHints;
import java.awt.image.BufferedImage;
import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.util.Base64;
import javax.imageio.ImageIO;
import java.util.List;
import java.util.Map;
import java.util.Objects;

/**
 * Mensajes de WhatsApp propios del flujo de cobros: botones con ids arbitrarios (hasta 3)
 * e imagen del QR CoDi. Los textos simples se delegan a {@link WhatsAppClientService}.
 */
@Service
public class WhatsAppCobrosMessenger {

    private static final Logger log = LoggerFactory.getLogger(WhatsAppCobrosMessenger.class);
    static final int MAX_TITULO_BOTON = 20;

    private final RestClient whatsAppRestClient;
    private final WhatsAppClientService whatsAppClientService;
    private final ClinicaRepository clinicaRepository;

    public WhatsAppCobrosMessenger(@Qualifier("whatsAppRestClient") RestClient whatsAppRestClient,
                                   WhatsAppClientService whatsAppClientService,
                                   ClinicaRepository clinicaRepository) {
        this.whatsAppRestClient = whatsAppRestClient;
        this.whatsAppClientService = whatsAppClientService;
        this.clinicaRepository = clinicaRepository;
    }

    public record Boton(String id, String titulo) {}

    public void texto(String phoneNumberId, String destino, String mensaje) {
        whatsAppClientService.enviarTexto(phoneNumberId, destino, mensaje);
    }

    /** Envía un texto desde el número de WhatsApp de la clínica (para avisos asíncronos, p. ej. al llegar un pago). */
    public void textoDesdeClinica(Long clinicaId, String destino, String mensaje) {
        texto(phoneIdDeClinica(clinicaId), destino, mensaje);
    }

    public void botonesDesdeClinica(Long clinicaId, String destino, String cuerpo, List<Boton> botones) {
        botones(phoneIdDeClinica(clinicaId), destino, cuerpo, botones);
    }

    public void botones(String phoneNumberId, String destino, String cuerpo, List<Boton> botones) {
        Objects.requireNonNull(destino, "destino");
        if (botones == null || botones.isEmpty() || botones.size() > 3) {
            throw new IllegalArgumentException("WhatsApp admite de 1 a 3 botones");
        }
        List<Map<String, Object>> acciones = botones.stream()
            .map(b -> Map.<String, Object>of("type", "reply",
                "reply", Map.of("id", b.id(), "title", recortar(b.titulo(), MAX_TITULO_BOTON))))
            .toList();
        Map<String, Object> payload = Map.of(
            "messaging_product", "whatsapp",
            "recipient_type", "individual",
            "to", normalizarTelefonoMeta(destino),
            "type", "interactive",
            "interactive", Map.of(
                "type", "button",
                "body", Map.of("text", recortar(cuerpo, 1024)),
                "action", Map.of("buttons", acciones)));
        whatsAppRestClient.post().uri("/{phoneNumberId}/messages", phoneNumberId)
            .body(payload).retrieve().toBodilessEntity();
    }

    /**
     * Sube el PNG del QR a WhatsApp (POST /{phone-id}/media) y lo envía como imagen con pie de foto.
     * Si no hay imagen (modo simulado), envía el texto del QR.
     */
    public void imagenQr(String phoneNumberId, String destino, String pngBase64, String qrString, String pie) {
        if (pngBase64 == null || pngBase64.isBlank()) {
            texto(phoneNumberId, destino, pie + "\n\nCódigo CoDi: " + qrString);
            return;
        }
        byte[] png;
        try {
            png = aPngRgb(Base64.getMimeDecoder().decode(quitarPrefijoDataUri(pngBase64)));
        } catch (IllegalArgumentException | IOException ex) {
            log.warn("La imagen QR de Pey no se pudo procesar ({}); se envía el QR como texto", ex.getMessage());
            texto(phoneNumberId, destino, pie + "\n\nCódigo CoDi: " + qrString);
            return;
        }
        MultiValueMap<String, Object> partes = new LinkedMultiValueMap<>();
        partes.add("messaging_product", "whatsapp");
        partes.add("type", "image/png");
        HttpHeaders h = new HttpHeaders();
        h.setContentType(MediaType.IMAGE_PNG);
        partes.add("file", new HttpEntity<>(new ByteArrayResource(png) {
            @Override
            public String getFilename() {
                return "qr-codi.png";
            }
        }, h));
        JsonNode subida = whatsAppRestClient.post().uri("/{phoneNumberId}/media", phoneNumberId)
            .contentType(MediaType.MULTIPART_FORM_DATA)
            .body(partes).retrieve().body(JsonNode.class);
        String mediaId = subida != null ? subida.path("id").asText(null) : null;
        if (mediaId == null) {
            log.warn("WhatsApp no devolvió id de media; se envía el QR como texto");
            texto(phoneNumberId, destino, pie + "\n\nCódigo CoDi: " + qrString);
            return;
        }
        Map<String, Object> payload = Map.of(
            "messaging_product", "whatsapp",
            "recipient_type", "individual",
            "to", normalizarTelefonoMeta(destino),
            "type", "image",
            "image", Map.of("id", mediaId, "caption", recortar(pie, 1024)));
        whatsAppRestClient.post().uri("/{phoneNumberId}/messages", phoneNumberId)
            .body(payload).retrieve().toBodilessEntity();
        log.info("QR CoDi enviado como imagen a WhatsApp (media {})", mediaId);
        if (qrString != null && !qrString.isBlank()) {
            // Respaldo: si la imagen no se entrega o no se ve, queda el código en texto.
            texto(phoneNumberId, destino, "Código CoDi (por si no ves la imagen):\n" + qrString);
        }
    }

    /**
     * WhatsApp (error 131053) rechaza PNG de 1 bit o con paleta. Se vuelve a dibujar el QR como PNG RGB de 8 bits,
     * con margen blanco y escalado para que sea fácil de escanear.
     */
    static byte[] aPngRgb(byte[] original) throws IOException {
        BufferedImage src = ImageIO.read(new ByteArrayInputStream(original));
        if (src == null) {
            throw new IOException("formato de imagen no reconocido");
        }
        int escala = Math.max(1, 600 / Math.max(src.getWidth(), src.getHeight()));
        int margen = 40;
        int w = src.getWidth() * escala + 2 * margen;
        int h = src.getHeight() * escala + 2 * margen;
        BufferedImage rgb = new BufferedImage(w, h, BufferedImage.TYPE_INT_RGB);
        Graphics2D g = rgb.createGraphics();
        try {
            g.setColor(Color.WHITE);
            g.fillRect(0, 0, w, h);
            g.setRenderingHint(RenderingHints.KEY_INTERPOLATION, RenderingHints.VALUE_INTERPOLATION_NEAREST_NEIGHBOR);
            g.drawImage(src, margen, margen, src.getWidth() * escala, src.getHeight() * escala, null);
        } finally {
            g.dispose();
        }
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        ImageIO.write(rgb, "png", out);
        return out.toByteArray();
    }

    /** Pey puede devolver la imagen como "data:image/png;base64,..."; WhatsApp necesita solo los bytes. */
    static String quitarPrefijoDataUri(String imagen) {
        int coma = imagen.indexOf(',');
        return imagen.startsWith("data:") && coma >= 0 ? imagen.substring(coma + 1) : imagen.strip();
    }

    public String phoneIdDeClinica(Long clinicaId) {
        return clinicaRepository.findById(clinicaId).map(Clinica::getWhatsappPhoneId).orElse(null);
    }

    /** Igual que en WhatsAppClientService: Meta envía 521XXXXXXXXXX pero exige 52XXXXXXXXXX para responder. */
    static String normalizarTelefonoMeta(String telefono) {
        if (telefono != null && telefono.startsWith("521") && telefono.length() == 13) {
            return "52" + telefono.substring(3);
        }
        return telefono;
    }

    static String recortar(String s, int max) {
        if (s == null) {
            return "";
        }
        return s.length() <= max ? s : s.substring(0, max - 1) + "…";
    }
}
