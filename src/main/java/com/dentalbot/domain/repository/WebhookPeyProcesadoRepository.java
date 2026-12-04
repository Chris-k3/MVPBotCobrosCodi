package com.dentalbot.domain.repository;

import com.dentalbot.domain.entity.WebhookPeyProcesado;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.stereotype.Repository;

@Repository
public interface WebhookPeyProcesadoRepository extends JpaRepository<WebhookPeyProcesado, String> {
}
