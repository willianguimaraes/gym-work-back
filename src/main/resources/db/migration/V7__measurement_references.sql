-- Ponto de referência pessoal de cada medida ("3 cm acima do umbigo"), para medir sempre no mesmo lugar.
-- Uma linha por usuário e medida; referência apagada simplesmente não tem linha.

CREATE TABLE measurement_references (
    id         UUID          PRIMARY KEY,
    user_id    UUID          NOT NULL REFERENCES users (id) ON DELETE CASCADE,
    type       VARCHAR(20)   NOT NULL,
    note       VARCHAR(200)  NOT NULL,
    created_at TIMESTAMPTZ   NOT NULL,
    updated_at TIMESTAMPTZ   NOT NULL,
    version    BIGINT        NOT NULL DEFAULT 0,
    CONSTRAINT uk_measurement_references_type UNIQUE (user_id, type),
    CONSTRAINT ck_measurement_references_type CHECK (type IN (
        'SHOULDERS', 'CHEST', 'WAIST', 'ABDOMEN', 'ARM_RIGHT', 'ARM_LEFT', 'FOREARM_RIGHT', 'FOREARM_LEFT',
        'THIGH_RIGHT', 'THIGH_LEFT', 'CALF_RIGHT', 'CALF_LEFT'))
);
