package com.dentalbot.domain.entity;

import jakarta.persistence.*;

import java.time.LocalDateTime;

@Entity
@Table(name = "mensajes_procesados")
public class MensajeProcesado {

    @Id
    @Column(name = "wamid", nullable = false, length = 120)
    private String wamid;

    @Column(name = "clinica_id", nullable = false)
    private Long clinicaId;

    @Column(name = "procesado_en", nullable = false)
    private LocalDateTime procesadoEn = LocalDateTime.now();

    public MensajeProcesado() {
    }

    public MensajeProcesado(String wamid, Long clinicaId, LocalDateTime procesadoEn) {
        this.wamid = wamid;
        this.clinicaId = clinicaId;
        this.procesadoEn = procesadoEn != null ? procesadoEn : LocalDateTime.now();
    }

    public String getWamid() {
        return wamid;
    }

    public void setWamid(String wamid) {
        this.wamid = wamid;
    }

    public Long getClinicaId() {
        return clinicaId;
    }

    public void setClinicaId(Long clinicaId) {
        this.clinicaId = clinicaId;
    }

    public LocalDateTime getProcesadoEn() {
        return procesadoEn;
    }

    public void setProcesadoEn(LocalDateTime procesadoEn) {
        this.procesadoEn = procesadoEn;
    }
}
