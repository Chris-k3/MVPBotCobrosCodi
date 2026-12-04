package com.dentalbot.domain.entity;

import jakarta.persistence.*;

@Entity
@Table(name = "usuarios_autorizados")
public class UsuarioAutorizado {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(name = "clinica_id", nullable = false)
    private Long clinicaId;

    @Column(name = "telefono", nullable = false, unique = true, length = 30)
    private String telefono;

    @Column(name = "nombre", nullable = false, length = 100)
    private String nombre;

    @Column(name = "rol", nullable = false, length = 30)
    private String rol = "DOCTOR";

    @Column(name = "activo", nullable = false)
    private Boolean activo = true;

    public UsuarioAutorizado() {
    }

    public UsuarioAutorizado(Long id, Long clinicaId, String telefono, String nombre, String rol, Boolean activo) {
        this.id = id;
        this.clinicaId = clinicaId;
        this.telefono = telefono;
        this.nombre = nombre;
        this.rol = rol != null ? rol : "DOCTOR";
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

    public String getTelefono() {
        return telefono;
    }

    public void setTelefono(String telefono) {
        this.telefono = telefono;
    }

    public String getNombre() {
        return nombre;
    }

    public void setNombre(String nombre) {
        this.nombre = nombre;
    }

    public String getRol() {
        return rol;
    }

    public void setRol(String rol) {
        this.rol = rol;
    }

    public Boolean getActivo() {
        return activo;
    }

    public void setActivo(Boolean activo) {
        this.activo = activo;
    }
}
