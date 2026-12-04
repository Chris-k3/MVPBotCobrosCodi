package com.dentalbot.domain.entity;

import jakarta.persistence.*;

import java.math.BigDecimal;

@Entity
@Table(name = "especialistas")
public class Especialista {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(name = "clinica_id", nullable = false)
    private Long clinicaId;

    @Column(name = "nombre", nullable = false, length = 100)
    private String nombre;

    @Column(name = "alias_busqueda", nullable = false, length = 100)
    private String aliasBusqueda;

    @Column(name = "especialidad", nullable = false, length = 60)
    private String especialidad;

    @Column(name = "porcentaje_comision", nullable = false, precision = 5, scale = 2)
    private BigDecimal porcentajeComision = BigDecimal.ZERO;

    @Column(name = "descuenta_laboratorio", nullable = false)
    private Boolean descuentaLaboratorio = true;

    @Column(name = "activo", nullable = false)
    private Boolean activo = true;

    /** WhatsApp del doctor (formato de Meta, ej. 5214421234567) para avisarle su comisión. Opcional. */
    @Column(name = "telefono", length = 30)
    private String telefono;

    public Especialista() {
    }

    public Especialista(Long id, Long clinicaId, String nombre, String aliasBusqueda, String especialidad, BigDecimal porcentajeComision, Boolean descuentaLaboratorio, Boolean activo) {
        this.id = id;
        this.clinicaId = clinicaId;
        this.nombre = nombre;
        this.aliasBusqueda = aliasBusqueda;
        this.especialidad = especialidad;
        this.porcentajeComision = porcentajeComision != null ? porcentajeComision : BigDecimal.ZERO;
        this.descuentaLaboratorio = descuentaLaboratorio != null ? descuentaLaboratorio : true;
        this.activo = activo != null ? activo : true;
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

    public String getNombre() {
        return nombre;
    }

    public void setNombre(String nombre) {
        this.nombre = nombre;
    }

    public String getAliasBusqueda() {
        return aliasBusqueda;
    }

    public void setAliasBusqueda(String aliasBusqueda) {
        this.aliasBusqueda = aliasBusqueda;
    }

    public String getEspecialidad() {
        return especialidad;
    }

    public void setEspecialidad(String especialidad) {
        this.especialidad = especialidad;
    }

    public BigDecimal getPorcentajeComision() {
        return porcentajeComision;
    }

    public void setPorcentajeComision(BigDecimal porcentajeComision) {
        this.porcentajeComision = porcentajeComision;
    }

    public Boolean getDescuentaLaboratorio() {
        return descuentaLaboratorio;
    }

    public void setDescuentaLaboratorio(Boolean descuentaLaboratorio) {
        this.descuentaLaboratorio = descuentaLaboratorio;
    }

    public Boolean getActivo() {
        return activo;
    }

    public void setActivo(Boolean activo) {
        this.activo = activo;
    }

    public String getTelefono() {
        return telefono;
    }

    public void setTelefono(String telefono) {
        this.telefono = telefono;
    }
}
