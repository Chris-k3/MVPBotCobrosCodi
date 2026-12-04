package com.dentalbot.domain.repository;

import com.dentalbot.domain.entity.UsuarioAutorizado;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.stereotype.Repository;

import java.util.Optional;

@Repository
public interface UsuarioAutorizadoRepository extends JpaRepository<UsuarioAutorizado, Long> {
    Optional<UsuarioAutorizado> findByTelefonoAndActivoTrue(String telefono);
}
