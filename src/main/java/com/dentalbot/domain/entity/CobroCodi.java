package com.dentalbot.domain.entity;

import com.dentalbot.domain.enums.CanalCobro;
import com.dentalbot.domain.enums.EstadoCobro;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Table;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.UUID;

/**
 * Solicitud de cobro CoDi enviada (o por enviar) a un paciente a través de la API de Pey.
 * <p>
 * Una {@link Transaccion} puede tener varios cobros: parcialidades (anticipo + saldo) y reenvíos
 * cuando un cobro expira sin pagarse. La comisión del doctor se devenga aquí, al confirmarse el pago.
 */
@Entity
@Table(name = "cobros_codi")
public class CobroCodi {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(name = "clinica_id")
    private Long clinicaId;

    @Column(name = "transaccion_id")
    private Long transaccionId;

    @Column(name = "lote_confirmacion_id")
    private UUID loteConfirmacionId;

    @Column(name = "especialista_id")
    private Long especialistaId;

    @Column(name = "paciente")
    private String paciente;

    @Column(name = "concepto")
    private String concepto;

    @Column(name = "telefono_paciente")
    private String telefonoPaciente;

    @Enumerated(EnumType.STRING)
    @Column(name = "canal")
    private CanalCobro canal;

    @Column(name = "monto", precision = 12, scale = 2)
    private BigDecimal monto;

    @Column(name = "monto_pagado", precision = 12, scale = 2)
    private BigDecimal montoPagado;

    @Column(name = "comision_devengada", precision = 12, scale = 2)
    private BigDecimal comisionDevengada = BigDecimal.ZERO;

    @Enumerated(EnumType.STRING)
    @Column(name = "estado")
    private EstadoCobro estado = EstadoCobro.BORRADOR;

    @Column(name = "num_ref")
    private String numRef;

    @Column(name = "pey_transaction_id")
    private String peyTransactionId;

    @Column(name = "codi_id")
    private String codiId;

    @Column(name = "qr_id")
    private String qrId;

    @Column(name = "qr_string")
    private String qrString;

    @Column(name = "intento")
    private Integer intento = 1;

    @Column(name = "cobro_origen_id")
    private Long cobroOrigenId;

    @Column(name = "simulado")
    private Boolean simulado = false;

    @Column(name = "error_mensaje")
    private String errorMensaje;

    @Column(name = "creado_por_telefono")
    private String creadoPorTelefono;

    @Column(name = "creado_en")
    private LocalDateTime creadoEn;

    @Column(name = "enviado_en")
    private LocalDateTime enviadoEn;

    @Column(name = "expira_en")
    private LocalDateTime expiraEn;

    @Column(name = "pagado_en")
    private LocalDateTime pagadoEn;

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

    public Long getTransaccionId() {
        return transaccionId;
    }

    public void setTransaccionId(Long transaccionId) {
        this.transaccionId = transaccionId;
    }

    public UUID getLoteConfirmacionId() {
        return loteConfirmacionId;
    }

    public void setLoteConfirmacionId(UUID loteConfirmacionId) {
        this.loteConfirmacionId = loteConfirmacionId;
    }

    public Long getEspecialistaId() {
        return especialistaId;
    }

    public void setEspecialistaId(Long especialistaId) {
        this.especialistaId = especialistaId;
    }

    public String getPaciente() {
        return paciente;
    }

    public void setPaciente(String paciente) {
        this.paciente = paciente;
    }

    public String getConcepto() {
        return concepto;
    }

    public void setConcepto(String concepto) {
        this.concepto = concepto;
    }

    public String getTelefonoPaciente() {
        return telefonoPaciente;
    }

    public void setTelefonoPaciente(String telefonoPaciente) {
        this.telefonoPaciente = telefonoPaciente;
    }

    public CanalCobro getCanal() {
        return canal;
    }

    public void setCanal(CanalCobro canal) {
        this.canal = canal;
    }

    public BigDecimal getMonto() {
        return monto;
    }

    public void setMonto(BigDecimal monto) {
        this.monto = monto;
    }

    public BigDecimal getMontoPagado() {
        return montoPagado;
    }

    public void setMontoPagado(BigDecimal montoPagado) {
        this.montoPagado = montoPagado;
    }

    public BigDecimal getComisionDevengada() {
        return comisionDevengada;
    }

    public void setComisionDevengada(BigDecimal comisionDevengada) {
        this.comisionDevengada = comisionDevengada;
    }

    public EstadoCobro getEstado() {
        return estado;
    }

    public void setEstado(EstadoCobro estado) {
        this.estado = estado;
    }

    public String getNumRef() {
        return numRef;
    }

    public void setNumRef(String numRef) {
        this.numRef = numRef;
    }

    public String getPeyTransactionId() {
        return peyTransactionId;
    }

    public void setPeyTransactionId(String peyTransactionId) {
        this.peyTransactionId = peyTransactionId;
    }

    public String getCodiId() {
        return codiId;
    }

    public void setCodiId(String codiId) {
        this.codiId = codiId;
    }

    public String getQrId() {
        return qrId;
    }

    public void setQrId(String qrId) {
        this.qrId = qrId;
    }

    public String getQrString() {
        return qrString;
    }

    public void setQrString(String qrString) {
        this.qrString = qrString;
    }

    public Integer getIntento() {
        return intento;
    }

    public void setIntento(Integer intento) {
        this.intento = intento;
    }

    public Long getCobroOrigenId() {
        return cobroOrigenId;
    }

    public void setCobroOrigenId(Long cobroOrigenId) {
        this.cobroOrigenId = cobroOrigenId;
    }

    public Boolean getSimulado() {
        return simulado;
    }

    public void setSimulado(Boolean simulado) {
        this.simulado = simulado;
    }

    public String getErrorMensaje() {
        return errorMensaje;
    }

    public void setErrorMensaje(String errorMensaje) {
        this.errorMensaje = errorMensaje;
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

    public LocalDateTime getEnviadoEn() {
        return enviadoEn;
    }

    public void setEnviadoEn(LocalDateTime enviadoEn) {
        this.enviadoEn = enviadoEn;
    }

    public LocalDateTime getExpiraEn() {
        return expiraEn;
    }

    public void setExpiraEn(LocalDateTime expiraEn) {
        this.expiraEn = expiraEn;
    }

    public LocalDateTime getPagadoEn() {
        return pagadoEn;
    }

    public void setPagadoEn(LocalDateTime pagadoEn) {
        this.pagadoEn = pagadoEn;
    }

}
