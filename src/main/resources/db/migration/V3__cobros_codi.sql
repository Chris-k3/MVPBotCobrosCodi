-- V3: Cobros CoDi vía API de Pey, comisiones devengadas al pago y recuperación de cobros.
-- No modifica datos existentes: solo amplía restricciones y agrega columnas/tablas nuevas.

-- 1) Nuevo método de pago CODI
ALTER TABLE transacciones DROP CONSTRAINT IF EXISTS transacciones_metodo_pago_check;
ALTER TABLE transacciones ADD CONSTRAINT transacciones_metodo_pago_check
    CHECK (metodo_pago IN ('EFECTIVO', 'TRANSFERENCIA', 'TARJETA', 'CODI'));

-- 2) Teléfono de WhatsApp de cada doctor, para avisarle su comisión al llegar el pago
ALTER TABLE especialistas ADD COLUMN telefono VARCHAR(30);

-- 3) Solicitudes de cobro CoDi (una transacción puede tener varias: parcialidades y reenvíos)
CREATE TABLE cobros_codi (
    id                  BIGSERIAL PRIMARY KEY,
    clinica_id          BIGINT NOT NULL REFERENCES clinicas(id),
    transaccion_id      BIGINT NOT NULL REFERENCES transacciones(id),
    lote_confirmacion_id UUID NOT NULL,
    especialista_id     BIGINT REFERENCES especialistas(id),
    paciente            VARCHAR(120),
    concepto            VARCHAR(40) NOT NULL,
    telefono_paciente   VARCHAR(10),
    canal               VARCHAR(20) NOT NULL CHECK (canal IN ('PUSH_CELULAR', 'QR')),
    monto               NUMERIC(12,2) NOT NULL CHECK (monto > 0),
    monto_pagado        NUMERIC(12,2),
    comision_devengada  NUMERIC(12,2) NOT NULL DEFAULT 0.00,
    estado              VARCHAR(20) NOT NULL
        CHECK (estado IN ('BORRADOR', 'ENVIADO', 'PAGADO', 'EXPIRADO', 'FALLIDO', 'REEMPLAZADO', 'CANCELADO')),
    num_ref             VARCHAR(7) NOT NULL,
    pey_transaction_id  VARCHAR(64),
    codi_id             VARCHAR(40),
    qr_id               VARCHAR(64),
    qr_string           TEXT,
    intento             INT NOT NULL DEFAULT 1,
    cobro_origen_id     BIGINT REFERENCES cobros_codi(id),
    simulado            BOOLEAN NOT NULL DEFAULT FALSE,
    error_mensaje       VARCHAR(300),
    creado_por_telefono VARCHAR(30) NOT NULL,
    creado_en           TIMESTAMP NOT NULL DEFAULT CURRENT_TIMESTAMP,
    enviado_en          TIMESTAMP,
    expira_en           TIMESTAMP,
    pagado_en           TIMESTAMP
);

CREATE INDEX idx_cobro_clinica_estado ON cobros_codi(clinica_id, estado);
CREATE INDEX idx_cobro_lote ON cobros_codi(lote_confirmacion_id);
CREATE INDEX idx_cobro_transaccion ON cobros_codi(transaccion_id);
CREATE UNIQUE INDEX uq_cobro_pey_tx ON cobros_codi(pey_transaction_id) WHERE pey_transaction_id IS NOT NULL;
CREATE INDEX idx_cobro_pagado ON cobros_codi(clinica_id, estado, pagado_en);

-- 4) Idempotencia de webhooks de Pey (Standard Webhooks: header webhook-id)
CREATE TABLE webhooks_pey_procesados (
    webhook_id   VARCHAR(120) PRIMARY KEY,
    recibido_en  TIMESTAMP NOT NULL DEFAULT CURRENT_TIMESTAMP
);
