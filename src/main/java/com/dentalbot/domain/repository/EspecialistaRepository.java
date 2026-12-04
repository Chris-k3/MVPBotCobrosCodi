package com.dentalbot.domain.repository;

import com.dentalbot.domain.entity.Especialista;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.stereotype.Repository;

import java.util.List;

@Repository
public interface EspecialistaRepository extends JpaRepository<Especialista, Long> {
    List<Especialista> findByClinicaIdAndActivoTrue(Long clinicaId);
}
