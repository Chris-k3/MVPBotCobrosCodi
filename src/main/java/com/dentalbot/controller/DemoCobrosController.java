package com.dentalbot.controller;

import com.dentalbot.domain.entity.CobroCodi;
import com.dentalbot.domain.repository.CobroCodiRepository;
import com.dentalbot.dto.cobros.CorteCajaCodiDTO;
import com.dentalbot.service.cobros.ConciliacionCodiService;
import com.dentalbot.service.cobros.CorteCajaCodiService;
import com.dentalbot.service.cobros.PagoCodiService.PagoRegistrado;
import com.dentalbot.service.pey.PeySimuladoGateway;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.math.BigDecimal;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;

/**
 * Endpoints de demo, SOLO en modo SIMULADO ({@code app.pey.modo=SIMULADO}). En modo REAL no existen.
 * <ul>
 *   <li>GET  /api/demo/cobros?clinicaId=1          → lista de cobros</li>
 *   <li>POST /api/demo/cobros/{id}/pagar            → simula que el paciente pagó (dispara comisión y avisos)</li>
 *   <li>POST /api/demo/cobros/{id}/pagar?viaConsulta=true → lo marca pagado en la pasarela y deja que la
 *       consulta de respaldo lo detecte (prueba el camino sin webhook)</li>
 *   <li>GET  /api/demo/corte?clinicaId=1            → corte del día en JSON</li>
 * </ul>
 */
@RestController
@RequestMapping("/api/demo")
@ConditionalOnProperty(name = "app.pey.modo", havingValue = "SIMULADO", matchIfMissing = true)
public class DemoCobrosController {

    private final CobroCodiRepository cobroRepository;
    private final ConciliacionCodiService conciliacion;
    private final CorteCajaCodiService corteService;
    private final PeySimuladoGateway pasarelaSimulada;

    public DemoCobrosController(CobroCodiRepository cobroRepository, ConciliacionCodiService conciliacion,
                                CorteCajaCodiService corteService, PeySimuladoGateway pasarelaSimulada) {
        this.cobroRepository = cobroRepository;
        this.conciliacion = conciliacion;
        this.corteService = corteService;
        this.pasarelaSimulada = pasarelaSimulada;
    }

    @GetMapping("/cobros")
    public List<Map<String, Object>> cobros(@RequestParam(defaultValue = "1") Long clinicaId) {
        return cobroRepository.findAll().stream()
            .filter(c -> c.getClinicaId().equals(clinicaId))
            .map(DemoCobrosController::resumen)
            .toList();
    }

    @PostMapping("/cobros/{id}/pagar")
    public ResponseEntity<Map<String, Object>> pagar(@PathVariable Long id,
                                                     @RequestParam(required = false) BigDecimal monto,
                                                     @RequestParam(defaultValue = "false") boolean viaConsulta) {
        Optional<CobroCodi> cobro = cobroRepository.findById(id);
        if (cobro.isEmpty()) {
            return ResponseEntity.notFound().build();
        }
        if (viaConsulta && cobro.get().getPeyTransactionId() != null) {
            pasarelaSimulada.marcarPagada(cobro.get().getPeyTransactionId());
            return ResponseEntity.accepted().body(Map.of("mensaje",
                "Marcado como pagado en la pasarela simulada; la consulta de respaldo lo registrará en menos de 1 minuto."));
        }
        Optional<PagoRegistrado> pago = conciliacion.confirmarPago(id, monto, cobro.get().getPeyTransactionId());
        Map<String, Object> r = new LinkedHashMap<>(resumen(cobroRepository.findById(id).orElseThrow()));
        r.put("registrado", pago.isPresent());
        pago.ifPresent(p -> r.put("saldoRestante", p.saldoRestante()));
        return ResponseEntity.ok(r);
    }

    @GetMapping("/corte")
    public CorteCajaCodiDTO corte(@RequestParam(defaultValue = "1") Long clinicaId) {
        return corteService.calcular(clinicaId, null);
    }

    private static Map<String, Object> resumen(CobroCodi c) {
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("id", c.getId());
        m.put("paciente", c.getPaciente());
        m.put("concepto", c.getConcepto());
        m.put("monto", c.getMonto());
        m.put("estado", c.getEstado());
        m.put("canal", c.getCanal());
        m.put("intento", c.getIntento());
        m.put("montoPagado", c.getMontoPagado());
        m.put("comisionDevengada", c.getComisionDevengada());
        m.put("expiraEn", c.getExpiraEn());
        m.put("simulado", c.getSimulado());
        return m;
    }
}
