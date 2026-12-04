package com.dentalbot.service.cobros;

import com.dentalbot.domain.entity.CobroCodi;
import com.dentalbot.domain.entity.Transaccion;
import com.dentalbot.domain.enums.EstadoCobro;
import com.dentalbot.domain.repository.CobroCodiRepository;
import com.dentalbot.domain.repository.TransaccionRepository;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.time.Clock;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Optional;

/**
 * Registro del pago de un cobro CoDi y devengo de la comisión del doctor.
 * <p>
 * Reglas:
 * <ul>
 *   <li>Idempotente: si el cobro ya está PAGADO no hace nada (webhook y consulta de respaldo pueden llegar juntos;
 *       la fila se bloquea con PESSIMISTIC_WRITE).</li>
 *   <li>La comisión total ya la calculó {@code FinanzasDomainService} al pre-registrar (regla de laboratorio).
 *       Aquí se devenga en proporción a lo pagado: comisión × pagado / total.</li>
 *   <li>El pago que liquida el tratamiento se lleva el residuo, para que la suma de comisiones devengadas
 *       sea exactamente la comisión total, sin centavos perdidos por redondeo.</li>
 * </ul>
 */
@Service
public class PagoCodiService {

    private static final Logger log = LoggerFactory.getLogger(PagoCodiService.class);

    private final CobroCodiRepository cobroRepository;
    private final TransaccionRepository transaccionRepository;
    private final Clock clock;

    public PagoCodiService(CobroCodiRepository cobroRepository, TransaccionRepository transaccionRepository,
                           Clock clockCobros) {
        this.cobroRepository = cobroRepository;
        this.transaccionRepository = transaccionRepository;
        this.clock = clockCobros;
    }

    /** Lo que pasó con el pago, para notificar al doctor y a la clínica. */
    public record PagoRegistrado(CobroCodi cobro, Transaccion transaccion, BigDecimal comisionDevengada,
                                 BigDecimal pagadoAcumulado, BigDecimal saldoRestante) {
        public boolean liquidado() {
            return saldoRestante.signum() == 0;
        }
    }

    /**
     * @param montoReportado monto que Pey reporta como pagado; null = el monto solicitado.
     * @param peyTransactionId id de transacción de Pey (para cobros por QR llega hasta el pago).
     * @return vacío si el cobro no existe o ya estaba pagado.
     */
    @Transactional
    public Optional<PagoRegistrado> registrarPago(Long cobroId, BigDecimal montoReportado, String peyTransactionId) {
        CobroCodi cobro = cobroRepository.findByIdParaActualizar(cobroId).orElse(null);
        if (cobro == null) {
            log.warn("Pago para cobro inexistente {}", cobroId);
            return Optional.empty();
        }
        if (cobro.getEstado() == EstadoCobro.PAGADO) {
            log.info("Cobro {} ya estaba pagado; evento duplicado ignorado", cobroId);
            return Optional.empty();
        }
        if (cobro.getEstado() == EstadoCobro.BORRADOR || cobro.getEstado() == EstadoCobro.CANCELADO) {
            log.warn("Pago recibido para cobro {} en estado {}; se registra de todos modos", cobroId, cobro.getEstado());
        }
        Transaccion tx = transaccionRepository.findById(cobro.getTransaccionId())
            .orElseThrow(() -> new IllegalStateException("Cobro " + cobroId + " sin transacción"));

        BigDecimal pagado = Dinero.escalar(montoReportado != null ? montoReportado : cobro.getMonto());
        List<CobroCodi> previos = cobroRepository.findByTransaccionId(tx.getId()).stream()
            .filter(c -> c.getEstado() == EstadoCobro.PAGADO && !c.getId().equals(cobro.getId()))
            .toList();

        BigDecimal pagadoPrevio = previos.stream().map(c -> Dinero.escalar(c.getMontoPagado()))
            .reduce(Dinero.CERO, BigDecimal::add);
        BigDecimal comisionPrevia = previos.stream().map(c -> Dinero.escalar(c.getComisionDevengada()))
            .reduce(Dinero.CERO, BigDecimal::add);

        BigDecimal total = Dinero.escalar(tx.getMontoBruto());
        BigDecimal comisionTotal = Dinero.escalar(tx.getComisionCalculada());
        BigDecimal acumulado = pagadoPrevio.add(pagado);

        BigDecimal comision = calcularComisionDevengada(comisionTotal, comisionPrevia, total, pagado, acumulado);

        cobro.setEstado(EstadoCobro.PAGADO);
        cobro.setMontoPagado(pagado);
        cobro.setComisionDevengada(comision);
        cobro.setPagadoEn(LocalDateTime.now(clock));
        if (peyTransactionId != null && cobro.getPeyTransactionId() == null) {
            cobro.setPeyTransactionId(peyTransactionId);
        }
        CobroCodi guardado = cobroRepository.save(cobro);
        BigDecimal saldo = total.subtract(acumulado).max(Dinero.CERO);
        log.info("Cobro {} PAGADO: {} (comisión devengada {}, saldo {})", cobroId, pagado, comision, saldo);
        return Optional.of(new PagoRegistrado(guardado, tx, comision, acumulado, saldo));
    }

    /** Comisión proporcional a lo pagado; el pago que liquida se lleva el residuo. Nunca negativa. */
    static BigDecimal calcularComisionDevengada(BigDecimal comisionTotal, BigDecimal comisionPrevia, BigDecimal total,
                                                BigDecimal pagado, BigDecimal acumulado) {
        if (comisionTotal.signum() == 0 || total.signum() == 0) {
            return Dinero.CERO;
        }
        if (acumulado.compareTo(total) >= 0) {
            return comisionTotal.subtract(comisionPrevia).max(Dinero.CERO);
        }
        BigDecimal proporcional = comisionTotal.multiply(pagado).divide(total, Dinero.ESCALA, Dinero.REDONDEO);
        return proporcional.min(comisionTotal.subtract(comisionPrevia)).max(Dinero.CERO);
    }
}
