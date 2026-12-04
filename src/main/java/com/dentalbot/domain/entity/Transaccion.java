package com.dentalbot.domain.entity;

import com.dentalbot.domain.enums.EstadoTransaccion;
import com.dentalbot.domain.enums.MetodoPago;
import com.dentalbot.domain.enums.TipoMovimiento;
import jakarta.persistence.*;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.UUID;

@Entity
@Table(name = "transacciones", indexes = {
    @Index(name = "idx_tx_lote", columnList = "lote_confirmacion_id"),
    @Index(name = "idx_tx_clinica_fecha", columnList = "clinica_id, estado, creado_en")
})
public class Transaccion {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(name = "clinica_id", nullable = false)
    private Long clinicaId;

    @Column(name = "especialista_id")
    private Long especialistaId;

    @Column(name = "lote_confirmacion_id", nullable = false)
    private UUID loteConfirmacionId;

    @Enumerated(EnumType.STRING)
    @Column(name = "tipo", nullable = false, length = 15)
    private TipoMovimiento tipo;

    @Column(name = "categoria", nullable = false, length = 80)
    private String categoria;

    @Column(name = "paciente_o_proveedor", length = 120)
    private String pacienteOProveedor;

    @Column(name = "monto_bruto", nullable = false, precision = 12, scale = 2)
    private BigDecimal montoBruto;

    @Column(name = "costo_laboratorio", nullable = false, precision = 12, scale = 2)
    private BigDecimal costoLaboratorio = BigDecimal.ZERO;

    @Column(name = "comision_calculada", nullable = false, precision = 12, scale = 2)
    private BigDecimal comisionCalculada = BigDecimal.ZERO;

    @Enumerated(EnumType.STRING)
    @Column(name = "metodo_pago", nullable = false, length = 20)
    private MetodoPago metodoPago;

    @Enumerated(EnumType.STRING)
    @Column(name = "estado", nullable = false, length = 20)
    private EstadoTransaccion estado = EstadoTransaccion.PENDIENTE;

    @Column(name = "creado_por_telefono", nullable = false, length = 30)
    private String creadoPorTelefono;

    @Column(name = "creado_en", nullable = false)
    private LocalDateTime creadoEn = LocalDateTime.now();

    public Transaccion() {
    }

    public Transaccion(Long id, Long clinicaId, Long especialistaId, UUID loteConfirmacionId, TipoMovimiento tipo,
                       String categoria, String pacienteOProveedor, BigDecimal montoBruto, BigDecimal costoLaboratorio,
                       BigDecimal comisionCalculada, MetodoPago metodoPago, EstadoTransaccion estado,
                       String creadoPorTelefono, LocalDateTime creadoEn) {
        this.id = id;
        this.clinicaId = clinicaId;
        this.especialistaId = especialistaId;
        this.loteConfirmacionId = loteConfirmacionId;
        this.tipo = tipo;
        this.categoria = categoria;
        this.pacienteOProveedor = pacienteOProveedor;
        this.montoBruto = montoBruto;
        this.costoLaboratorio = costoLaboratorio != null ? costoLaboratorio : BigDecimal.ZERO;
        this.comisionCalculada = comisionCalculada != null ? comisionCalculada : BigDecimal.ZERO;
        this.metodoPago = metodoPago;
        this.estado = estado != null ? estado : EstadoTransaccion.PENDIENTE;
        this.creadoPorTelefono = creadoPorTelefono;
        this.creadoEn = creadoEn != null ? creadoEn : LocalDateTime.now();
    }

    public Long getId() {
        return id;
    }

    public void setId(Long id) {
        this.id = id;
    }

    public Long getClinicaId() {
        return clinicaId;
    }

    public void setClinicaId(Long clinicaId) {
        this.clinicaId = clinicaId;
    }

    public Long getEspecialistaId() {
        return especialistaId;
    }

    public void setEspecialistaId(Long especialistaId) {
        this.especialistaId = especialistaId;
    }

    public UUID getLoteConfirmacionId() {
        return loteConfirmacionId;
    }

    public void setLoteConfirmacionId(UUID loteConfirmacionId) {
        this.loteConfirmacionId = loteConfirmacionId;
    }

    public TipoMovimiento getTipo() {
        return tipo;
    }

    public void setTipo(TipoMovimiento tipo) {
        this.tipo = tipo;
    }

    public String getCategoria() {
        return categoria;
    }

    public void setCategoria(String categoria) {
        this.categoria = categoria;
    }

    public String getPacienteOProveedor() {
        return pacienteOProveedor;
    }

    public void setPacienteOProveedor(String pacienteOProveedor) {
        this.pacienteOProveedor = pacienteOProveedor;
    }

    public BigDecimal getMontoBruto() {
        return montoBruto;
    }

    public void setMontoBruto(BigDecimal montoBruto) {
        this.montoBruto = montoBruto;
    }

    public BigDecimal getCostoLaboratorio() {
        return costoLaboratorio;
    }

    public void setCostoLaboratorio(BigDecimal costoLaboratorio) {
        this.costoLaboratorio = costoLaboratorio;
    }

    public BigDecimal getComisionCalculada() {
        return comisionCalculada;
    }

    public void setComisionCalculada(BigDecimal comisionCalculada) {
        this.comisionCalculada = comisionCalculada;
    }

    public MetodoPago getMetodoPago() {
        return metodoPago;
    }

    public void setMetodoPago(MetodoPago metodoPago) {
        this.metodoPago = metodoPago;
    }

    public EstadoTransaccion getEstado() {
        return estado;
    }

    public void setEstado(EstadoTransaccion estado) {
        this.estado = estado;
    }

    public String getCreadoPorTelefono() {
        return creadoPorTelefono;
    }

    public void setCreadoPorTelefono(String creadoPorTelefono) {
        this.creadoPorTelefono = creadoPorTelefono;
    }

    public LocalDateTime getCreadoEn() {
        return creadoEn;
    }

    public void setCreadoEn(LocalDateTime creadoEn) {
        this.creadoEn = creadoEn;
    }
}
