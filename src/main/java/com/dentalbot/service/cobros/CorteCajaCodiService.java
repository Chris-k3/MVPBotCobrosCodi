package com.dentalbot.service.cobros;

import com.dentalbot.config.PeyProperties;
import com.dentalbot.domain.entity.CobroCodi;
import com.dentalbot.domain.entity.Especialista;
import com.dentalbot.domain.entity.Transaccion;
import com.dentalbot.domain.enums.EstadoCobro;
import com.dentalbot.domain.enums.EstadoTransaccion;
import com.dentalbot.domain.enums.MetodoPago;
import com.dentalbot.domain.enums.TipoMovimiento;
import com.dentalbot.domain.repository.CobroCodiRepository;
import com.dentalbot.domain.repository.EspecialistaRepository;
import com.dentalbot.domain.repository.TransaccionRepository;
import com.dentalbot.dto.cobros.CorteCajaCodiDTO;
import com.dentalbot.dto.cobros.CorteCajaCodiDTO.CobroPendienteDTO;
import com.dentalbot.dto.cobros.CorteCajaCodiDTO.ComisionDoctorDTO;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.time.Clock;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.LocalTime;
import java.time.format.DateTimeFormatter;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.function.Function;
import java.util.stream.Collectors;

/**
 * Corte de caja con CoDi y consultas rápidas por WhatsApp ("comisiones", "pendientes", "¿cuánto llevo hoy?").
 * <p>
 * Reglas de conteo:
 * <ul>
 *   <li>Efectivo, transferencia y tarjeta: transacciones CONFIRMADAS del día (como el corte original).</li>
 *   <li>CoDi: solo cobros PAGADOS, por fecha de pago. Una transacción CoDi confirmada pero no pagada
 *       aparece en "pendientes", no en ingresos.</li>
 *   <li>Comisiones CoDi: la comisión devengada al llegar cada pago.</li>
 * </ul>
 */
@Service
public class CorteCajaCodiService {

    private static final DateTimeFormatter FECHA = DateTimeFormatter.ofPattern("dd/MM/yyyy", Locale.forLanguageTag("es-MX"));

    private final TransaccionRepository transaccionRepository;
    private final CobroCodiRepository cobroRepository;
    private final EspecialistaRepository especialistaRepository;
    private final PeyProperties props;
    private final Clock clock;

    public CorteCajaCodiService(TransaccionRepository transaccionRepository, CobroCodiRepository cobroRepository,
                                EspecialistaRepository especialistaRepository, PeyProperties props,
                                Clock clockCobros) {
        this.transaccionRepository = transaccionRepository;
        this.cobroRepository = cobroRepository;
        this.especialistaRepository = especialistaRepository;
        this.props = props;
        this.clock = clockCobros;
    }

    @Transactional(readOnly = true)
    public CorteCajaCodiDTO calcular(Long clinicaId, LocalDate fecha) {
        Objects.requireNonNull(clinicaId, "clinicaId");
        LocalDate dia = fecha != null ? fecha : LocalDate.now(clock);
        LocalDateTime inicio = dia.atStartOfDay();
        LocalDateTime fin = dia.atTime(LocalTime.MAX);

        Map<Long, Especialista> especialistas = especialistaRepository.findByClinicaIdAndActivoTrue(clinicaId).stream()
            .collect(Collectors.toMap(Especialista::getId, Function.identity(), (a, b) -> a));

        BigDecimal efectivo = Dinero.CERO;
        BigDecimal transferencia = Dinero.CERO;
        BigDecimal tarjeta = Dinero.CERO;
        BigDecimal egresos = Dinero.CERO;
        BigDecimal comisiones = Dinero.CERO;
        Map<Long, Acumulado> porDoctor = new LinkedHashMap<>();

        for (Transaccion tx : transaccionRepository.findByClinicaIdAndEstadoAndCreadoEnBetween(clinicaId,
            EstadoTransaccion.CONFIRMADO, inicio, fin)) {
            BigDecimal monto = Dinero.escalar(tx.getMontoBruto());
            if (tx.getTipo() == TipoMovimiento.EGRESO) {
                egresos = egresos.add(monto);
                continue;
            }
            if (tx.getMetodoPago() == MetodoPago.CODI) {
                continue; // se cuenta al llegar el pago, desde cobros_codi
            }
            switch (tx.getMetodoPago()) {
                case EFECTIVO -> efectivo = efectivo.add(monto);
                case TRANSFERENCIA -> transferencia = transferencia.add(monto);
                case TARJETA -> tarjeta = tarjeta.add(monto);
                default -> { }
            }
            BigDecimal comision = Dinero.escalar(tx.getComisionCalculada());
            comisiones = comisiones.add(comision);
            acumular(porDoctor, tx.getEspecialistaId(), monto, comision);
        }

        BigDecimal codi = Dinero.CERO;
        boolean simulados = false;
        for (CobroCodi c : cobroRepository.findByClinicaIdAndEstadoAndPagadoEnBetween(clinicaId, EstadoCobro.PAGADO,
            inicio, fin)) {
            BigDecimal pagado = Dinero.escalar(c.getMontoPagado());
            BigDecimal comision = Dinero.escalar(c.getComisionDevengada());
            codi = codi.add(pagado);
            comisiones = comisiones.add(comision);
            acumular(porDoctor, c.getEspecialistaId(), pagado, comision);
            simulados |= Boolean.TRUE.equals(c.getSimulado());
        }

        List<CobroPendienteDTO> pendientes = pendientes(clinicaId);
        BigDecimal totalIngresos = efectivo.add(transferencia).add(tarjeta).add(codi);
        BigDecimal utilidad = totalIngresos.subtract(egresos).subtract(comisiones);
        BigDecimal ahorro = Dinero.porcentaje(codi, props.porcentajeTerminal());

        List<ComisionDoctorDTO> doctores = porDoctor.entrySet().stream()
            .filter(e -> e.getKey() != null)
            .map(e -> new ComisionDoctorDTO(e.getKey(),
                Optional.ofNullable(especialistas.get(e.getKey())).map(Especialista::getNombre).orElse("Doctor #" + e.getKey()),
                e.getValue().cobrado, e.getValue().comision, e.getValue().movimientos))
            .sorted(Comparator.comparing(ComisionDoctorDTO::comision).reversed())
            .toList();

        CorteCajaCodiDTO sinReporte = new CorteCajaCodiDTO(dia, efectivo, transferencia, tarjeta, codi, totalIngresos,
            egresos, comisiones, utilidad, ahorro, doctores, pendientes, simulados, null);
        return new CorteCajaCodiDTO(dia, efectivo, transferencia, tarjeta, codi, totalIngresos, egresos, comisiones,
            utilidad, ahorro, doctores, pendientes, simulados, reporte(sinReporte));
    }

    /** Cobros enviados que no se han pagado (vigentes, expirados o fallidos), de cualquier día. */
    @Transactional(readOnly = true)
    public List<CobroPendienteDTO> pendientes(Long clinicaId) {
        return cobroRepository.findByClinicaIdAndEstadoIn(clinicaId, CobroCodiService.RECUPERABLES).stream()
            .sorted(Comparator.comparing(CobroCodi::getCreadoEn))
            .map(c -> new CobroPendienteDTO(c.getId(), c.getPaciente() == null ? "Paciente" : c.getPaciente(),
                Dinero.escalar(c.getMonto()), c.getEstado().name(), c.getIntento()))
            .toList();
    }

    /** Respuesta a "comisiones": una línea por doctor. */
    @Transactional(readOnly = true)
    public String mensajeComisiones(Long clinicaId) {
        CorteCajaCodiDTO corte = calcular(clinicaId, null);
        StringBuilder sb = new StringBuilder("👩‍⚕️ *Comisiones de hoy* (" + corte.fecha().format(FECHA) + ")\n\n");
        if (corte.comisionesPorDoctor().isEmpty()) {
            sb.append("Aún no hay pagos con comisión hoy.");
        }
        for (ComisionDoctorDTO d : corte.comisionesPorDoctor()) {
            sb.append("• ").append(d.nombre()).append(": ").append(Dinero.moneda(d.comision()))
                .append(" (cobrado ").append(Dinero.moneda(d.cobrado())).append(", ")
                .append(d.movimientos()).append(d.movimientos() == 1 ? " pago" : " pagos").append(")\n");
        }
        return sb.toString().trim() + avisoSimulado(corte);
    }

    /** Respuesta a "pendientes". */
    @Transactional(readOnly = true)
    public String mensajePendientes(Long clinicaId) {
        List<CobroPendienteDTO> pendientes = pendientes(clinicaId);
        if (pendientes.isEmpty()) {
            return "✅ No hay cobros pendientes.";
        }
        StringBuilder sb = new StringBuilder("⏳ *Cobros pendientes*\n\n");
        BigDecimal total = Dinero.CERO;
        for (CobroPendienteDTO p : pendientes) {
            sb.append("• ").append(p.paciente()).append(": ").append(Dinero.moneda(p.monto()))
                .append(" · ").append(etiquetaEstado(p.estado())).append('\n');
            total = total.add(p.monto());
        }
        sb.append("\nTotal por cobrar: ").append(Dinero.moneda(total))
            .append("\nPara reenviar di: \"reenvíale el cobro a <paciente>\".");
        return sb.toString();
    }

    /**
     * Respuesta a "¿cuánto llevo hoy?". Si quien pregunta es un doctor registrado (por teléfono), responde
     * con su comisión; si no, con el resumen de la clínica.
     */
    @Transactional(readOnly = true)
    public String mensajeCuantoLlevo(Long clinicaId, String telefonoRemitente) {
        CorteCajaCodiDTO corte = calcular(clinicaId, null);
        Optional<Especialista> doctor = especialistaPorTelefono(clinicaId, telefonoRemitente);
        if (doctor.isPresent()) {
            ComisionDoctorDTO d = corte.comisionesPorDoctor().stream()
                .filter(x -> x.especialistaId().equals(doctor.get().getId())).findFirst()
                .orElse(new ComisionDoctorDTO(doctor.get().getId(), doctor.get().getNombre(), Dinero.CERO, Dinero.CERO, 0));
            return "💰 " + d.nombre() + ", hoy llevas *" + Dinero.moneda(d.comision()) + "* de comisión"
                + " (" + d.movimientos() + (d.movimientos() == 1 ? " pago" : " pagos") + ", cobrado "
                + Dinero.moneda(d.cobrado()) + ")." + avisoSimulado(corte);
        }
        return "📈 *Hoy llevas " + Dinero.moneda(corte.totalIngresos()) + "* cobrado"
            + " (CoDi " + Dinero.moneda(corte.ingresosCodi()) + ")\n"
            + "Comisiones: " + Dinero.moneda(corte.totalComisiones()) + "\n"
            + "Por cobrar: " + Dinero.moneda(corte.totalPendiente()) + " en " + corte.pendientes().size()
            + (corte.pendientes().size() == 1 ? " cobro" : " cobros") + avisoSimulado(corte);
    }

    /** Comisión devengada hoy por un doctor (para el aviso "llevas hoy" al llegar un pago). */
    @Transactional(readOnly = true)
    public BigDecimal comisionDelDia(Long clinicaId, Long especialistaId) {
        return calcular(clinicaId, null).comisionesPorDoctor().stream()
            .filter(d -> d.especialistaId().equals(especialistaId))
            .map(ComisionDoctorDTO::comision).findFirst().orElse(Dinero.CERO);
    }

    public Optional<Especialista> especialistaPorTelefono(Long clinicaId, String telefono) {
        String buscado = Dinero.telefono10(telefono);
        if (buscado == null) {
            return Optional.empty();
        }
        return especialistaRepository.findByClinicaIdAndActivoTrue(clinicaId).stream()
            .filter(e -> buscado.equals(Dinero.telefono10(e.getTelefono())))
            .findFirst();
    }

    // =====================================================================================

    private String reporte(CorteCajaCodiDTO c) {
        StringBuilder sb = new StringBuilder();
        sb.append("📊 *Corte de Caja - ").append(c.fecha().format(FECHA)).append("*\n\n");
        sb.append("*Ingresos*\n");
        sb.append("📲 CoDi: ").append(Dinero.moneda(c.ingresosCodi())).append('\n');
        sb.append("💵 Efectivo: ").append(Dinero.moneda(c.ingresosEfectivo())).append('\n');
        sb.append("🏦 Transferencia: ").append(Dinero.moneda(c.ingresosTransferencia())).append('\n');
        sb.append("💳 Tarjeta: ").append(Dinero.moneda(c.ingresosTarjeta())).append('\n');
        sb.append("➡️ Total cobrado: ").append(Dinero.moneda(c.totalIngresos())).append("\n\n");

        sb.append("*Comisiones por doctor*\n");
        if (c.comisionesPorDoctor().isEmpty()) {
            sb.append("Sin comisiones hoy.\n");
        }
        for (ComisionDoctorDTO d : c.comisionesPorDoctor()) {
            sb.append("👩‍⚕️ ").append(d.nombre()).append(": ").append(Dinero.moneda(d.comision())).append('\n');
        }
        sb.append("Total comisiones: ").append(Dinero.moneda(c.totalComisiones())).append("\n\n");

        sb.append("🔴 Egresos: ").append(Dinero.moneda(c.totalEgresos())).append('\n');
        sb.append("✅ *Utilidad neta clínica: ").append(Dinero.moneda(c.utilidadNetaClinica())).append("*\n\n");

        if (!c.pendientes().isEmpty()) {
            sb.append("⏳ Por cobrar: ").append(Dinero.moneda(c.totalPendiente())).append(" (")
                .append(c.pendientes().size()).append(c.pendientes().size() == 1 ? " cobro" : " cobros")
                .append(")\n");
        }
        if (c.ingresosCodi().signum() > 0) {
            sb.append("💡 Ahorro estimado vs terminal (").append(props.porcentajeTerminal().stripTrailingZeros()
                    .toPlainString()).append("%): ").append(Dinero.moneda(c.ahorroEstimadoVsTerminal())).append('\n');
        }
        return sb.toString().trim() + avisoSimulado(c);
    }

    private static String avisoSimulado(CorteCajaCodiDTO c) {
        return c.incluyeSimulados() ? "\n\n_Incluye pagos SIMULADOS (modo demo)._" : "";
    }

    private static String etiquetaEstado(String estado) {
        return switch (estado) {
            case "ENVIADO" -> "esperando pago";
            case "EXPIRADO" -> "expiró sin pago";
            case "FALLIDO" -> "no se pudo enviar";
            default -> estado.toLowerCase(Locale.ROOT);
        };
    }

    private static void acumular(Map<Long, Acumulado> mapa, Long especialistaId, BigDecimal cobrado,
                                 BigDecimal comision) {
        if (especialistaId == null) {
            return;
        }
        Acumulado a = mapa.computeIfAbsent(especialistaId, k -> new Acumulado());
        a.cobrado = a.cobrado.add(cobrado);
        a.comision = a.comision.add(comision);
        a.movimientos++;
    }

    private static final class Acumulado {
        BigDecimal cobrado = Dinero.CERO;
        BigDecimal comision = Dinero.CERO;
        int movimientos;
    }
}
