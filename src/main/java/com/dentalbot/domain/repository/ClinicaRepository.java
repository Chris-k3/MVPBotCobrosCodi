package com.dentalbot.domain.repository;

import com.dentalbot.domain.entity.Clinica;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.stereotype.Repository;

import java.util.Optional;

@Repository
public interface ClinicaRepository extends JpaRepository<Clinica, Long> {
    Optional<Clinica> findByWhatsappPhoneId(String whatsappPhoneId);
}
