package com.dentalbot.scheduler;

import com.dentalbot.domain.entity.Clinica;
import com.dentalbot.domain.repository.ClinicaRepository;
import com.dentalbot.dto.cobros.CorteCajaCodiDTO;
import com.dentalbot.service.WhatsAppClientService;
import com.dentalbot.service.cobros.CorteCajaCodiService;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

@Component
public class CorteCajaScheduler {

    private static final Logger log = LoggerFactory.getLogger(CorteCajaScheduler.class);

    private final ClinicaRepository clinicaRepository;
    private final CorteCajaCodiService corteCajaCodiService;
    private final WhatsAppClientService whatsAppClientService;

    public CorteCajaScheduler(ClinicaRepository clinicaRepository,
                              CorteCajaCodiService corteCajaCodiService,
                              WhatsAppClientService whatsAppClientService) {
        this.clinicaRepository = clinicaRepository;
        this.corteCajaCodiService = corteCajaCodiService;
        this.whatsAppClientService = whatsAppClientService;
    }

    @Scheduled(cron = "0 0 20 * * *", zone = "America/Mexico_City")
    public void enviarCortesDiarios() {
        for (Clinica clinica : clinicaRepository.findAll()) {
            if (!Boolean.TRUE.equals(clinica.getActivo())) {
                continue;
            }
            try {
                CorteCajaCodiDTO corte = corteCajaCodiService.calcular(clinica.getId(), null);
                whatsAppClientService.enviarTexto(clinica.getWhatsappPhoneId(), clinica.getTelefonoDueno(),
                    corte.reporteFormateadoWhatsApp());
            } catch (Exception ex) {
                log.error("Error enviando corte diario de clínica {}: {}", clinica.getId(), ex.getMessage(), ex);
            }
        }
    }
}
