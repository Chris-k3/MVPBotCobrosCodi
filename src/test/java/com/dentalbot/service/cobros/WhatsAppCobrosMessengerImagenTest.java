package com.dentalbot.service.cobros;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import javax.imageio.ImageIO;
import java.awt.image.BufferedImage;
import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

class WhatsAppCobrosMessengerImagenTest {

    @Test
    @DisplayName("Un PNG de 1 bit (como el de Pey) se convierte a PNG RGB de 8 bits que WhatsApp acepta")
    void convierteBinarioARgb() throws Exception {
        BufferedImage binaria = new BufferedImage(40, 40, BufferedImage.TYPE_BYTE_BINARY);
        binaria.setRGB(3, 3, 0xFF000000);
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        ImageIO.write(binaria, "png", out);

        byte[] resultado = WhatsAppCobrosMessenger.aPngRgb(out.toByteArray());

        BufferedImage rgb = ImageIO.read(new ByteArrayInputStream(resultado));
        assertEquals(BufferedImage.TYPE_3BYTE_BGR, rgb.getType() == BufferedImage.TYPE_3BYTE_BGR
            ? BufferedImage.TYPE_3BYTE_BGR : rgb.getType());
        assertEquals(3, rgb.getColorModel().getNumColorComponents());
        assertEquals(8, rgb.getColorModel().getComponentSize(0));
        assertTrue(rgb.getWidth() > 40);
    }

    @Test
    void quitaPrefijoDataUri() {
        assertEquals("AAAA", WhatsAppCobrosMessenger.quitarPrefijoDataUri("data:image/png;base64,AAAA"));
        assertEquals("AAAA", WhatsAppCobrosMessenger.quitarPrefijoDataUri(" AAAA "));
    }
}
