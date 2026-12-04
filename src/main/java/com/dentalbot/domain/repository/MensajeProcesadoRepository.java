package com.dentalbot.domain.repository;

import com.dentalbot.domain.entity.MensajeProcesado;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.stereotype.Repository;

@Repository
public interface MensajeProcesadoRepository extends JpaRepository<MensajeProcesado, String> {
}
