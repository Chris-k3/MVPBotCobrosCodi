package com.dentalbot.config;

import com.dentalbot.service.FinanzasDomainService;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

import java.time.Clock;

/** Beans del módulo de cobros CoDi. */
@Configuration
public class CobrosConfig {

    /** Reloj en hora de CDMX: todas las fechas de cobros, pagos y cortes usan esta zona. */
    @Bean
    public Clock clockCobros() {
        return Clock.system(FinanzasDomainService.ZONA_CLINICA);
    }
}
