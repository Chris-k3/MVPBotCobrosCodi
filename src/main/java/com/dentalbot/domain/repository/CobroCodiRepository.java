package com.dentalbot.domain.repository;

import com.dentalbot.domain.entity.CobroCodi;
import com.dentalbot.domain.enums.EstadoCobro;
import jakarta.persistence.LockModeType;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.stereotype.Repository;

import java.time.LocalDateTime;
import java.util.Collection;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

@Repository
public interface CobroCodiRepository extends JpaRepository<CobroCodi, Long> {

    /** Bloquea la fila para que webhook y consulta de respaldo no registren el mismo pago dos veces. */
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select c from CobroCodi c where c.id = :id")
    Optional<CobroCodi> findByIdParaActualizar(@Param("id") Long id);

    Optional<CobroCodi> findByPeyTransactionId(String peyTransactionId);

    /** Cobros por QR: el webhook codi.qr.payment_received trae el IDC del QR en codiQrId. */
    Optional<CobroCodi> findFirstByQrIdOrderByIdDesc(String qrId);

    Optional<CobroCodi> findByIdAndClinicaId(Long id, Long clinicaId);

    List<CobroCodi> findByLoteConfirmacionIdAndClinicaIdAndEstado(UUID loteId, Long clinicaId, EstadoCobro estado);

    List<CobroCodi> findByTransaccionId(Long transaccionId);

    List<CobroCodi> findByEstado(EstadoCobro estado);

    List<CobroCodi> findByClinicaIdAndEstadoIn(Long clinicaId, Collection<EstadoCobro> estados);

    List<CobroCodi> findByClinicaIdAndEstadoAndPagadoEnBetween(Long clinicaId, EstadoCobro estado,
                                                               LocalDateTime inicio, LocalDateTime fin);
}
