-- Inscrições de notificação (Web Push) de cada aparelho: usadas para avisar o fim do descanso com o
-- celular bloqueado. Uma linha por aparelho/navegador; o endpoint é único (o serviço de push o gera).

CREATE TABLE push_subscriptions (
    id         UUID           PRIMARY KEY,
    user_id    UUID           NOT NULL REFERENCES users (id) ON DELETE CASCADE,
    endpoint   VARCHAR(1000)  NOT NULL,
    p256dh     VARCHAR(100)   NOT NULL,
    auth       VARCHAR(50)    NOT NULL,
    created_at TIMESTAMPTZ    NOT NULL,
    updated_at TIMESTAMPTZ    NOT NULL,
    version    BIGINT         NOT NULL DEFAULT 0,
    CONSTRAINT uk_push_subscriptions_endpoint UNIQUE (endpoint)
);

CREATE INDEX ix_push_subscriptions_user ON push_subscriptions (user_id);
