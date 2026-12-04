package com.dentalbot.service;

import com.dentalbot.domain.entity.Especialista;
import com.dentalbot.domain.entity.Transaccion;
import com.dentalbot.domain.enums.EstadoTransaccion;
import com.dentalbot.domain.enums.MetodoPago;
import com.dentalbot.domain.enums.TipoMovimiento;
import com.dentalbot.domain.repository.EspecialistaRepository;
import com.dentalbot.domain.repository.TransaccionRepository;
import com.dentalbot.dto.finanzas.CorteCajaDTO;
import com.dentalbot.dto.finanzas.ResultadoPreRegistroDTO;
import com.dentalbot.dto.gemini.ExtraccionFinancieraDTO;
import com.dentalbot.dto.gemini.ExtraccionFinancieraDTO.ItemMovimientoDTO;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.text.Normalizer;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.LocalTime;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Objects;
import java.util.Optional;
import java.util.UUID;

/**
 * Motor financiero determinista del bot.
 * <p>
 * Toda la aritmética monetaria se realiza con {@link BigDecimal}, escala 2 y {@link RoundingMode#HALF_UP}.
 * El LLM nunca calcula dinero: este servicio recibe la extracción estructurada y realiza todos los cálculos.
 */
@Service
public class FinanzasDomainService {

    private static final Logger log = LoggerFactory.getLogger(FinanzasDomainService.class);

    public static final ZoneId ZONA_CLINICA = ZoneId.of("America/Mexico_City");

    private static final int ESCALA_MONEDA = 2;
    private static final RoundingMode REDONDEO = RoundingMode.HALF_UP;
    private static final BigDecimal CIEN = new BigDecimal("100");
    private static final BigDecimal CERO = BigDecimal.ZERO.setScale(ESCALA_MONEDA, REDONDEO);
    private static final String CATEGORIA_POR_DEFECTO = "General";
    private static final MetodoPago METODO_PAGO_POR_DEFECTO = MetodoPago.EFECTIVO;
    private static final Locale LOCALE_MX = Locale.forLanguageTag("es-MX");
    private static final DateTimeFormatter FORMATO_FECHA = DateTimeFormatter.ofPattern("dd/MM/yyyy", LOCALE_MX);

    private final TransaccionRepository transaccionRepository;
    private final EspecialistaRepository especialistaRepository;

    public FinanzasDomainService(TransaccionRepository transaccionRepository,
                                 EspecialistaRepository especialistaRepository) {
        this.transaccionRepository = transaccionRepository;
        this.especialistaRepository = especialistaRepository;
    }

    // =====================================================================================
    // RF-05 / RF-06: Pre-registro del lote en estado PENDIENTE
    // =====================================================================================

    /**
     * Crea un lote de transacciones PENDIENTES a partir de la extracción de Gemini.
     * Todas las transacciones del mismo mensaje comparten un único {@code loteConfirmacionId}.
     *
     * @throws IllegalArgumentException si la extracción es nula, vacía o no contiene movimientos válidos
     *                                  (el orquestador debe capturarla y responder con el mensaje RNF-01).
     */
    @Transactional
    public ResultadoPreRegistroDTO crearLotePendiente(Long clinicaId, String telefonoAutor, ExtraccionFinancieraDTO extraccion) {
        Objects.requireNonNull(clinicaId, "clinicaId es obligatorio");
        Objects.requireNonNull(telefonoAutor, "telefonoAutor es obligatorio");

        if (extraccion == null || extraccion.movimientos() == null || extraccion.movimientos().isEmpty()) {
            throw new IllegalArgumentException("La extracción no contiene movimientos financieros");
        }

        List<Especialista> especialistas = especialistaRepository.findByClinicaIdAndActivoTrue(clinicaId);
        UUID loteId = UUID.randomUUID();
        LocalDateTime ahora = LocalDateTime.now(ZONA_CLINICA);

        List<Transaccion> transacciones = new ArrayList<>();
        List<String> nombresEspecialistaPorTx = new ArrayList<>();

        for (ItemMovimientoDTO item : extraccion.movimientos()) {
            if (!esMovimientoValido(item)) {
                log.warn("Movimiento descartado por datos incompletos o inválidos: {}", item);
                continue;
            }

            Optional<Especialista> especialista = resolverEspecialista(item.nombreEspecialista(), especialistas);

            BigDecimal montoBruto = escalar(item.montoBruto());
            BigDecimal costoLaboratorio = noNegativo(escalar(item.costoLaboratorio()));
            BigDecimal comision = calcularComision(item.tipo(), montoBruto, costoLaboratorio, especialista.orElse(null));

            Transaccion tx = new Transaccion();
            tx.setClinicaId(clinicaId);
            tx.setEspecialistaId(especialista.map(Especialista::getId).orElse(null));
            tx.setLoteConfirmacionId(loteId);
            tx.setTipo(item.tipo());
            tx.setCategoria(textoONulo(item.categoria()) != null ? item.categoria().trim() : CATEGORIA_POR_DEFECTO);
            tx.setPacienteOProveedor(textoONulo(item.pacienteOProveedor()));
            tx.setMontoBruto(montoBruto);
            tx.setCostoLaboratorio(costoLaboratorio);
            tx.setComisionCalculada(comision);
            tx.setMetodoPago(item.metodoPago() != null ? item.metodoPago() : METODO_PAGO_POR_DEFECTO);
            tx.setEstado(EstadoTransaccion.PENDIENTE);
            tx.setCreadoPorTelefono(telefonoAutor);
            tx.setCreadoEn(ahora);

            transacciones.add(tx);
            nombresEspecialistaPorTx.add(especialista.map(Especialista::getNombre).orElse(null));
        }

        if (transacciones.isEmpty()) {
            throw new IllegalArgumentException("Ningún movimiento de la extracción tiene un monto válido");
        }

        transaccionRepository.saveAll(transacciones);
        log.info("Lote {} creado en clínica {} con {} movimiento(s) PENDIENTE(S)", loteId, clinicaId, transacciones.size());

        String resumen = construirResumenLote(transacciones, nombresEspecialistaPorTx);
        return new ResultadoPreRegistroDTO(loteId, transacciones.size(), resumen);
    }

    // =====================================================================================
    // RF-07: Confirmación / Descarte de lote completo
    // =====================================================================================

    /**
     * Cambia a CONFIRMADO todas las transacciones PENDIENTES del lote.
     *
     * @return número de transacciones afectadas (0 si el lote no existe o ya fue procesado).
     */
    @Transactional
    public int confirmarLote(UUID loteId, Long clinicaId) {
        return cambiarEstadoLote(loteId, clinicaId, EstadoTransaccion.CONFIRMADO);
    }

    /**
     * Cambia a DESCARTADO todas las transacciones PENDIENTES del lote.
     *
     * @return número de transacciones afectadas (0 si el lote no existe o ya fue procesado).
     */
    @Transactional
    public int descartarLote(UUID loteId, Long clinicaId) {
        return cambiarEstadoLote(loteId, clinicaId, EstadoTransaccion.DESCARTADO);
    }

    private int cambiarEstadoLote(UUID loteId, Long clinicaId, EstadoTransaccion nuevoEstado) {
        Objects.requireNonNull(loteId, "loteId es obligatorio");
        Objects.requireNonNull(clinicaId, "clinicaId es obligatorio");

        List<Transaccion> pendientes = transaccionRepository
            .findByLoteConfirmacionIdAndClinicaIdAndEstado(loteId, clinicaId, EstadoTransaccion.PENDIENTE);

        if (pendientes.isEmpty()) {
            log.info("Lote {} de clínica {} sin transacciones PENDIENTES; nada que cambiar a {}", loteId, clinicaId, nuevoEstado);
            return 0;
        }

        pendientes.forEach(tx -> tx.setEstado(nuevoEstado));
        transaccionRepository.saveAll(pendientes);
        log.info("Lote {} de clínica {}: {} transacción(es) -> {}", loteId, clinicaId, pendientes.size(), nuevoEstado);
        return pendientes.size();
    }

    // =====================================================================================
    // RF-08: Corte de caja diario
    // =====================================================================================

    /**
     * Calcula el corte de caja del día indicado considerando únicamente transacciones CONFIRMADAS.
     * Si {@code fecha} es nula se usa el día actual en America/Mexico_City.
     */
    @Transactional(readOnly = true)
    public CorteCajaDTO calcularCorteDelDia(Long clinicaId, LocalDate fecha) {
        Objects.requireNonNull(clinicaId, "clinicaId es obligatorio");
        LocalDate dia = fecha != null ? fecha : LocalDate.now(ZONA_CLINICA);

        LocalDateTime inicio = dia.atStartOfDay();
        LocalDateTime fin = dia.atTime(LocalTime.MAX);

        List<Transaccion> confirmadas = transaccionRepository
            .findByClinicaIdAndEstadoAndCreadoEnBetween(clinicaId, EstadoTransaccion.CONFIRMADO, inicio, fin);

        BigDecimal ingresosEfectivo = CERO;
        BigDecimal ingresosTransferencia = CERO;
        BigDecimal ingresosTarjeta = CERO;
        BigDecimal totalEgresos = CERO;
        BigDecimal totalComisiones = CERO;

        for (Transaccion tx : confirmadas) {
            BigDecimal monto = escalar(tx.getMontoBruto());
            if (tx.getTipo() == TipoMovimiento.INGRESO) {
                switch (tx.getMetodoPago()) {
                    case EFECTIVO -> ingresosEfectivo = ingresosEfectivo.add(monto);
                    case TRANSFERENCIA -> ingresosTransferencia = ingresosTransferencia.add(monto);
                    case TARJETA -> ingresosTarjeta = ingresosTarjeta.add(monto);
                }
                totalComisiones = totalComisiones.add(escalar(tx.getComisionCalculada()));
            } else if (tx.getTipo() == TipoMovimiento.EGRESO) {
                totalEgresos = totalEgresos.add(monto);
            }
        }

        BigDecimal totalIngresos = ingresosEfectivo.add(ingresosTransferencia).add(ingresosTarjeta);
        BigDecimal utilidadNeta = totalIngresos.subtract(totalEgresos).subtract(totalComisiones)
            .setScale(ESCALA_MONEDA, REDONDEO);

        String reporte = construirReporteCorte(dia, confirmadas.size(), ingresosEfectivo, ingresosTransferencia,
            ingresosTarjeta, totalIngresos, totalEgresos, totalComisiones, utilidadNeta);

        return new CorteCajaDTO(
            dia,
            ingresosEfectivo,
            ingresosTransferencia,
            ingresosTarjeta,
            totalIngresos,
            totalEgresos,
            totalComisiones,
            utilidadNeta,
            reporte
        );
    }

    // =====================================================================================
    // Reglas de cálculo (RF-05)
    // =====================================================================================

    /**
     * Comisión = round(BaseComisionable × Porcentaje / 100, 2).
     * BaseComisionable = max(0, MontoBruto − CostoLaboratorio) si el especialista descuenta laboratorio,
     * o MontoBruto en caso contrario. EGRESOS o ingresos sin especialista generan comisión 0.00.
     */
    private BigDecimal calcularComision(TipoMovimiento tipo, BigDecimal montoBruto, BigDecimal costoLaboratorio,
                                        Especialista especialista) {
        if (tipo != TipoMovimiento.INGRESO || especialista == null) {
            return CERO;
        }

        BigDecimal porcentaje = especialista.getPorcentajeComision() != null
            ? especialista.getPorcentajeComision()
            : BigDecimal.ZERO;

        BigDecimal base = Boolean.TRUE.equals(especialista.getDescuentaLaboratorio())
            ? montoBruto.subtract(costoLaboratorio).max(BigDecimal.ZERO)
            : montoBruto;

        return base.multiply(porcentaje).divide(CIEN, ESCALA_MONEDA, REDONDEO);
    }

    private boolean esMovimientoValido(ItemMovimientoDTO item) {
        return item != null
            && item.tipo() != null
            && item.montoBruto() != null
            && item.montoBruto().compareTo(BigDecimal.ZERO) > 0;
    }

    // =====================================================================================
    // Resolución de especialista por nombre/alias
    // =====================================================================================

    private Optional<Especialista> resolverEspecialista(String nombreDictado, List<Especialista> especialistas) {
        String buscado = normalizar(nombreDictado);
        if (buscado.isEmpty() || especialistas == null || especialistas.isEmpty()) {
            return Optional.empty();
        }

        // 1) Coincidencia exacta por alias o nombre
        for (Especialista e : especialistas) {
            if (buscado.equals(normalizar(e.getAliasBusqueda())) || buscado.equals(normalizar(e.getNombre()))) {
                return Optional.of(e);
            }
        }
        // 2) Coincidencia parcial: el texto dictado contiene el alias (ej. "la doctora laura")
        for (Especialista e : especialistas) {
            String alias = normalizar(e.getAliasBusqueda());
            if (!alias.isEmpty() && buscado.contains(alias)) {
                return Optional.of(e);
            }
        }
        log.warn("No se encontró especialista para el nombre dictado '{}'", nombreDictado);
        return Optional.empty();
    }

    private static String normalizar(String texto) {
        if (texto == null) {
            return "";
        }
        String sinAcentos = Normalizer.normalize(texto, Normalizer.Form.NFD).replaceAll("\\p{M}", "");
        return sinAcentos.toLowerCase(Locale.ROOT)
            .replaceAll("\\b(dra|dr|doctora|doctor)\\b\\.?", " ")
            .replaceAll("[^a-z0-9 ]", " ")
            .replaceAll("\\s+", " ")
            .trim();
    }

    // =====================================================================================
    // Utilidades BigDecimal
    // =====================================================================================

    private static BigDecimal escalar(BigDecimal valor) {
        return valor == null ? CERO : valor.setScale(ESCALA_MONEDA, REDONDEO);
    }

    private static BigDecimal noNegativo(BigDecimal valor) {
        return valor.signum() < 0 ? CERO : valor;
    }

    private static String textoONulo(String texto) {
        return (texto == null || texto.isBlank()) ? null : texto.trim();
    }

    private static String moneda(BigDecimal valor) {
        return String.format(LOCALE_MX, "$%,.2f", escalar(valor));
    }

    // =====================================================================================
    // Mensajes WhatsApp
    // =====================================================================================

    private String construirResumenLote(List<Transaccion> transacciones, List<String> nombresEspecialista) {
        StringBuilder sb = new StringBuilder();
        sb.append("📝 *Pre-registro de movimientos*\n\n");

        for (int i = 0; i < transacciones.size(); i++) {
            Transaccion tx = transacciones.get(i);
            boolean esIngreso = tx.getTipo() == TipoMovimiento.INGRESO;

            sb.append(i + 1).append(". ").append(esIngreso ? "🟢 INGRESO" : "🔴 EGRESO")
                .append(" · ").append(tx.getCategoria()).append('\n');
            if (tx.getPacienteOProveedor() != null) {
                sb.append("   ").append(esIngreso ? "Paciente: " : "Proveedor: ")
                    .append(tx.getPacienteOProveedor()).append('\n');
            }
            sb.append("   Monto: ").append(moneda(tx.getMontoBruto()))
                .append(" (").append(tx.getMetodoPago().name()).append(")\n");
            if (tx.getCostoLaboratorio().signum() > 0) {
                sb.append("   Laboratorio: ").append(moneda(tx.getCostoLaboratorio())).append('\n');
            }
            String especialista = nombresEspecialista.get(i);
            if (especialista != null) {
                sb.append("   Especialista: ").append(especialista)
                    .append(" · Comisión: ").append(moneda(tx.getComisionCalculada())).append('\n');
            }
            sb.append('\n');
        }

        sb.append("¿Confirmas el registro?");
        return sb.toString();
    }

    private String construirReporteCorte(LocalDate dia, int movimientos, BigDecimal efectivo, BigDecimal transferencia,
                                         BigDecimal tarjeta, BigDecimal totalIngresos, BigDecimal totalEgresos,
                                         BigDecimal totalComisiones, BigDecimal utilidadNeta) {
        return "📊 *Corte de Caja - " + dia.format(FORMATO_FECHA) + "*\n\n"
            + "*Ingresos*\n"
            + "💵 Efectivo: " + moneda(efectivo) + "\n"
            + "🏦 Transferencia: " + moneda(transferencia) + "\n"
            + "💳 Tarjeta: " + moneda(tarjeta) + "\n"
            + "➡️ Total Ingresos: " + moneda(totalIngresos) + "\n\n"
            + "🔴 Total Egresos: " + moneda(totalEgresos) + "\n"
            + "👩‍⚕️ Total Comisiones: " + moneda(totalComisiones) + "\n\n"
            + "✅ *Utilidad Neta Clínica: " + moneda(utilidadNeta) + "*\n"
            + "_Movimientos confirmados: " + movimientos + "_";
    }
}
