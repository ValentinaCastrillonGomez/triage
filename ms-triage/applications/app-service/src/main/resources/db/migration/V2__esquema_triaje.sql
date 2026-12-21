-- =====================================================================
-- Pacientes (fuente de verdad del triaje)
-- =====================================================================
CREATE TABLE pacientes (
    id                  UUID PRIMARY KEY,
    nombre_completo     VARCHAR(100) NOT NULL,
    edad                SMALLINT     NOT NULL CHECK (edad BETWEEN 0 AND 120),
    frecuencia_cardiaca SMALLINT     NOT NULL CHECK (frecuencia_cardiaca BETWEEN 20 AND 250),
    presion_sistolica   SMALLINT     NOT NULL CHECK (presion_sistolica BETWEEN 60 AND 260),
    presion_diastolica  SMALLINT     NOT NULL CHECK (presion_diastolica BETWEEN 30 AND 160),
    spo2                SMALLINT     NOT NULL CHECK (spo2 BETWEEN 70 AND 100),
    temperatura         NUMERIC(3,1) NOT NULL CHECK (temperatura BETWEEN 34.0 AND 42.0),
    dolor               SMALLINT     NOT NULL CHECK (dolor BETWEEN 0 AND 10),
    gcs                 SMALLINT     NOT NULL CHECK (gcs BETWEEN 3 AND 15),
    queja_principal     VARCHAR(500) NOT NULL,
    nivel               VARCHAR(20)  NOT NULL
        CHECK (nivel IN ('CRITICO', 'URGENTE', 'URGENTE_2', 'NO_URGENTE', 'NO_URGENTE_2')),
    sla_minutos         INTEGER      NOT NULL CHECK (sla_minutos > 0),
    estado              VARCHAR(20)  NOT NULL CHECK (estado IN ('REGISTRADO', 'EN_CONSULTA', 'ALTA')),
    fecha_registro      TIMESTAMPTZ  NOT NULL,
    fecha_cambio_estado TIMESTAMPTZ  NOT NULL,
    escalado            BOOLEAN      NOT NULL DEFAULT FALSE,
    fecha_escalamiento  TIMESTAMPTZ,
    CONSTRAINT ck_diastolica_menor CHECK (presion_diastolica < presion_sistolica),
    CONSTRAINT ck_escalamiento CHECK (escalado = (fecha_escalamiento IS NOT NULL))
);

-- Reporte de operación por rango de fechas (RF-05)
CREATE INDEX ix_pacientes_fecha_registro ON pacientes (fecha_registro);
-- Candidatos a escalamiento (RF-03): índice parcial, solo pacientes en espera no escalados
CREATE INDEX ix_pacientes_pendientes_sla ON pacientes (fecha_registro)
    WHERE estado = 'REGISTRADO' AND escalado = FALSE;

-- =====================================================================
-- Auditoría clínica (RN-04): solo inserción
-- =====================================================================
CREATE TABLE auditoria_clinica (
    id              BIGSERIAL PRIMARY KEY,
    paciente_id     UUID        NOT NULL REFERENCES pacientes (id),
    ts              TIMESTAMPTZ NOT NULL,
    estado_anterior VARCHAR(20),
    estado_nuevo    VARCHAR(20) NOT NULL,
    tipo_evento     VARCHAR(30) NOT NULL
        CHECK (tipo_evento IN ('REGISTRO', 'ENTRADA_CONSULTA', 'ESCALAMIENTO', 'ALTA'))
);

CREATE INDEX ix_auditoria_paciente ON auditoria_clinica (paciente_id, ts, id);
-- Primera entrada a consulta por paciente (RF-05)
CREATE INDEX ix_auditoria_entrada_consulta ON auditoria_clinica (paciente_id, ts)
    WHERE tipo_evento = 'ENTRADA_CONSULTA';

CREATE FUNCTION fn_auditoria_inmutable() RETURNS trigger AS $$
BEGIN
    RAISE EXCEPTION 'La auditoría clínica es inmutable: % no está permitido', TG_OP
        USING ERRCODE = 'insufficient_privilege';
END;
$$ LANGUAGE plpgsql;

CREATE TRIGGER tg_auditoria_sin_update_delete
    BEFORE UPDATE OR DELETE ON auditoria_clinica
    FOR EACH ROW EXECUTE FUNCTION fn_auditoria_inmutable();

CREATE TRIGGER tg_auditoria_sin_truncate
    BEFORE TRUNCATE ON auditoria_clinica
    FOR EACH STATEMENT EXECUTE FUNCTION fn_auditoria_inmutable();

-- =====================================================================
-- Transactional outbox
-- =====================================================================
CREATE TABLE outbox_eventos (
    secuencia    BIGSERIAL PRIMARY KEY,
    event_id     UUID        NOT NULL UNIQUE,
    paciente_id  UUID        NOT NULL,
    tipo_evento  VARCHAR(40) NOT NULL,
    payload      JSONB       NOT NULL,
    creado_en    TIMESTAMPTZ NOT NULL DEFAULT now(),
    publicado_en TIMESTAMPTZ,
    intentos     INTEGER     NOT NULL DEFAULT 0
);

CREATE INDEX ix_outbox_pendientes ON outbox_eventos (secuencia) WHERE publicado_en IS NULL;
