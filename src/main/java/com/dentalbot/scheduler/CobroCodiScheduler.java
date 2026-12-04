package com.dentalbot.scheduler;

import com.dentalbot.service.cobros.ConciliacionCodiService;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

/**
 * Cada minuto: consulta a Pey los cobros enviados (respaldo por si se pierde un webhook) y
 * marca como expirados los que vencieron, avisando al doctor con "Reenviar cobro" / "Mostrar QR".
 */
@Component
public class CobroCodiScheduler {

    private final ConciliacionCodiService conciliacion;

    public CobroCodiScheduler(ConciliacionCodiService conciliacion) {
        this.conciliacion = conciliacion;
    }

    @Scheduled(fixedDelayString = "${app.pey.revision-ms:60000}", initialDelay = 30000)
    public void revisar() {
        conciliacion.revisarCobrosVigentes();
    }
}
