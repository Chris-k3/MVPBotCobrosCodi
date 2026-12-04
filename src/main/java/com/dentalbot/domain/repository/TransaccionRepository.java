package com.dentalbot.domain.repository;

import com.dentalbot.domain.entity.Transaccion;
import com.dentalbot.domain.enums.EstadoTransaccion;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.stereotype.Repository;

import java.time.LocalDateTime;
import java.util.List;
import java.util.UUID;

@Repository
public interface TransaccionRepository extends JpaRepository<Transaccion, Long> {
    List<Transaccion> findByLoteConfirmacionIdAndClinicaIdAndEstado(UUID loteId, Long clinicaId, EstadoTransaccion estado);
    List<Transaccion> findByClinicaIdAndEstadoAndCreadoEnBetween(Long clinicaId, EstadoTransaccion estado, LocalDateTime inicio, LocalDateTime fin);
}
