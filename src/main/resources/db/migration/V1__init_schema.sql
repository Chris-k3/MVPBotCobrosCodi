CREATE TABLE clinicas (
    id BIGSERIAL PRIMARY KEY,
    nombre VARCHAR(120) NOT NULL,
    whatsapp_phone_id VARCHAR(64) UNIQUE NOT NULL,
    telefono_dueno VARCHAR(30) NOT NULL,
    activo BOOLEAN NOT NULL DEFAULT TRUE,
    creado_en TIMESTAMP NOT NULL DEFAULT CURRENT_TIMESTAMP
);

CREATE TABLE usuarios_autorizados (
    id BIGSERIAL PRIMARY KEY,
    clinica_id BIGINT NOT NULL REFERENCES clinicas(id),
    telefono VARCHAR(30) UNIQUE NOT NULL,
    nombre VARCHAR(100) NOT NULL,
    rol VARCHAR(30) NOT NULL DEFAULT 'DOCTOR',
    activo BOOLEAN NOT NULL DEFAULT TRUE
);

CREATE TABLE especialistas (
    id BIGSERIAL PRIMARY KEY,
    clinica_id BIGINT NOT NULL REFERENCES clinicas(id),
    nombre VARCHAR(100) NOT NULL,
    alias_busqueda VARCHAR(100) NOT NULL,
    especialidad VARCHAR(60) NOT NULL,
    porcentaje_comision NUMERIC(5,2) NOT NULL DEFAULT 0.00,
    descuenta_laboratorio BOOLEAN NOT NULL DEFAULT TRUE,
    activo BOOLEAN NOT NULL DEFAULT TRUE
);

CREATE TABLE mensajes_procesados (
    wamid VARCHAR(120) PRIMARY KEY,
    clinica_id BIGINT NOT NULL REFERENCES clinicas(id),
    procesado_en TIMESTAMP NOT NULL DEFAULT CURRENT_TIMESTAMP
);

CREATE TABLE transacciones (
    id BIGSERIAL PRIMARY KEY,
    clinica_id BIGINT NOT NULL REFERENCES clinicas(id),
    especialista_id BIGINT REFERENCES especialistas(id),
    lote_confirmacion_id UUID NOT NULL,
    tipo VARCHAR(15) NOT NULL CHECK (tipo IN ('INGRESO', 'EGRESO')),
    categoria VARCHAR(80) NOT NULL,
    paciente_o_proveedor VARCHAR(120),
    monto_bruto NUMERIC(12,2) NOT NULL,
    costo_laboratorio NUMERIC(12,2) NOT NULL DEFAULT 0.00,
    comision_calculada NUMERIC(12,2) NOT NULL DEFAULT 0.00,
    metodo_pago VARCHAR(20) NOT NULL CHECK (metodo_pago IN ('EFECTIVO', 'TRANSFERENCIA', 'TARJETA')),
    estado VARCHAR(20) NOT NULL DEFAULT 'PENDIENTE' CHECK (estado IN ('PENDIENTE', 'CONFIRMADO', 'DESCARTADO')),
    creado_por_telefono VARCHAR(30) NOT NULL,
    creado_en TIMESTAMP NOT NULL DEFAULT CURRENT_TIMESTAMP
);

CREATE INDEX idx_tx_lote ON transacciones(lote_confirmacion_id);
CREATE INDEX idx_tx_clinica_fecha ON transacciones(clinica_id, estado, creado_en);
