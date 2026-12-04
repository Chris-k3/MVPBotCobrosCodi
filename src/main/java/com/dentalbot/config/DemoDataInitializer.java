package com.dentalbot.config;

import com.dentalbot.domain.entity.UsuarioAutorizado;
import com.dentalbot.domain.repository.ClinicaRepository;
import com.dentalbot.domain.repository.UsuarioAutorizadoRepository;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

import java.util.LinkedHashSet;
import java.util.Set;

/**
 * Ajusta los datos demo con valores reales que NO deben ir en el repo (es público):
 * <ul>
 *   <li>{@code DEMO_WHATSAPP_PHONE_ID}: Phone Number ID de Meta para la clínica 1.</li>
 *   <li>{@code DEMO_TELEFONOS_AUTORIZADOS}: celulares de 10 dígitos separados por coma que pueden usar el bot.
 *       Se registran como 52XXXXXXXXXX y 521XXXXXXXXXX porque Meta envía cualquiera de los dos.</li>
 * </ul>
 * Si las variables están vacías no hace nada.
 */
@Component
public class DemoDataInitializer implements ApplicationRunner {

    private static final Logger log = LoggerFactory.getLogger(DemoDataInitializer.class);
    private static final long CLINICA_DEMO = 1L;

    private final ClinicaRepository clinicaRepository;
    private final UsuarioAutorizadoRepository usuarioRepository;
    private final String phoneId;
    private final String telefonos;

    public DemoDataInitializer(ClinicaRepository clinicaRepository, UsuarioAutorizadoRepository usuarioRepository,
                               @Value("${app.demo.whatsapp-phone-id:}") String phoneId,
                               @Value("${app.demo.telefonos-autorizados:}") String telefonos) {
        this.clinicaRepository = clinicaRepository;
        this.usuarioRepository = usuarioRepository;
        this.phoneId = phoneId;
        this.telefonos = telefonos;
    }

    @Override
    @Transactional
    public void run(ApplicationArguments args) {
        if (phoneId != null && !phoneId.isBlank()) {
            clinicaRepository.findById(CLINICA_DEMO).ifPresent(c -> {
                c.setWhatsappPhoneId(phoneId.trim());
                clinicaRepository.save(c);
                log.info("Clínica demo ligada al Phone Number ID de WhatsApp configurado");
            });
        }
        if (telefonos == null || telefonos.isBlank()) {
            return;
        }
        for (String t : telefonos.split(",")) {
            String diez = t.replaceAll("\\D", "");
            if (diez.length() > 10) {
                diez = diez.substring(diez.length() - 10);
            }
            if (diez.length() != 10) {
                continue;
            }
            for (String variante : variantes(diez)) {
                if (usuarioRepository.findByTelefonoAndActivoTrue(variante).isEmpty()) {
                    usuarioRepository.save(new UsuarioAutorizado(null, CLINICA_DEMO, variante, "Usuario demo",
                        "DOCTOR", true));
                }
            }
            log.info("Teléfono autorizado para el bot: ...{}", diez.substring(6));
        }
    }

    static Set<String> variantes(String diezDigitos) {
        Set<String> s = new LinkedHashSet<>();
        s.add("52" + diezDigitos);
        s.add("521" + diezDigitos);
        return s;
    }
}
