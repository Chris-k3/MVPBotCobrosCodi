package com.dentalbot.domain.entity;

import jakarta.persistence.*;

import java.time.LocalDateTime;

@Entity
@Table(name = "clinicas")
public class Clinica {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(name = "nombre", nullable = false, length = 120)
    private String nombre;

    @Column(name = "whatsapp_phone_id", nullable = false, unique = true, length = 64)
    private String whatsappPhoneId;

    @Column(name = "telefono_dueno", nullable = false, length = 30)
    private String telefonoDueno;

    @Column(name = "activo", nullable = false)
    private Boolean activo = true;

    @Column(name = "creado_en", nullable = false)
    private LocalDateTime creadoEn = LocalDateTime.now();

    public Clinica() {
    }

    public Clinica(Long id, String nombre, String whatsappPhoneId, String telefonoDueno, Boolean activo, LocalDateTime creadoEn) {
        this.id = id;
        this.nombre = nombre;
        this.whatsappPhoneId = whatsappPhoneId;
        this.telefonoDueno = telefonoDueno;
        this.activo = activo != null ? activo : true;
        this.creadoEn = creadoEn != null ? creadoEn : LocalDateTime.now();
    }

    public Long getId() {
        return id;
    }

    public void setId(Long id) {
        this.id = id;
    }

    public String getNombre() {
        return nombre;
    }

    public void setNombre(String nombre) {
        this.nombre = nombre;
    }

    public String getWhatsappPhoneId() {
        return whatsappPhoneId;
    }

    public void setWhatsappPhoneId(String whatsappPhoneId) {
        this.whatsappPhoneId = whatsappPhoneId;
    }

    public String getTelefonoDueno() {
        return telefonoDueno;
    }

    public void setTelefonoDueno(String telefonoDueno) {
        this.telefonoDueno = telefonoDueno;
    }

    public Boolean getActivo() {
        return activo;
    }

    public void setActivo(Boolean activo) {
        this.activo = activo;
    }

    public LocalDateTime getCreadoEn() {
        return creadoEn;
    }

    public void setCreadoEn(LocalDateTime creadoEn) {
        this.creadoEn = creadoEn;
    }
}
