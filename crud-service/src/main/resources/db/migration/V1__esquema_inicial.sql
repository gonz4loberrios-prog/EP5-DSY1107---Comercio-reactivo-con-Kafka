CREATE TABLE productos (
    id      VARCHAR(50) PRIMARY KEY,
    nombre  VARCHAR(200) NOT NULL,
    precio  NUMERIC(12,2) NOT NULL CHECK (precio > 0)
);

CREATE TABLE ventas (
    id              UUID PRIMARY KEY,
    event_id        VARCHAR(100) NOT NULL UNIQUE,
    correlation_id  VARCHAR(100) NOT NULL,
    cliente_id      VARCHAR(100) NOT NULL,
    tienda_id       VARCHAR(50)  NOT NULL,
    status          VARCHAR(20)  NOT NULL CHECK (status IN ('PENDING','PROCESSED','REJECTED')),
    subtotal        NUMERIC(14,2),
    descuento       NUMERIC(14,2),
    total           NUMERIC(14,2),
    motivo_rechazo  VARCHAR(500),
    etapa_rechazo   VARCHAR(50),
    items_json      TEXT NOT NULL,
    event_time      TIMESTAMPTZ NOT NULL,
    created_at      TIMESTAMPTZ NOT NULL,
    updated_at      TIMESTAMPTZ NOT NULL,
    version         BIGINT NOT NULL DEFAULT 0
);
CREATE INDEX idx_ventas_status ON ventas (status, updated_at DESC);
CREATE INDEX idx_ventas_cliente ON ventas (cliente_id, created_at DESC);

CREATE TABLE outbox (
    id              UUID PRIMARY KEY,
    aggregate_id    UUID NOT NULL,
    topic           VARCHAR(100) NOT NULL,
    msg_key         VARCHAR(100) NOT NULL,
    correlation_id  VARCHAR(100) NOT NULL,
    payload         TEXT NOT NULL,
    created_at      TIMESTAMPTZ NOT NULL,
    published_at    TIMESTAMPTZ,
    attempts        INT NOT NULL DEFAULT 0,
    last_error      VARCHAR(500)
);
CREATE INDEX idx_outbox_pendientes ON outbox (created_at) WHERE published_at IS NULL;

CREATE TABLE agregados_ventana (
    id               VARCHAR(150) PRIMARY KEY,
    tienda_id        VARCHAR(50) NOT NULL,
    window_start     TIMESTAMPTZ NOT NULL,
    window_end       TIMESTAMPTZ NOT NULL,
    cantidad_ventas  BIGINT NOT NULL,
    monto_total      NUMERIC(16,2) NOT NULL,
    updated_at       TIMESTAMPTZ NOT NULL
);

INSERT INTO productos (id, nombre, precio) VALUES
 ('P-001', 'Audífonos inalámbricos', 29990),
 ('P-002', 'Teclado mecánico', 45990),
 ('P-003', 'Mouse gamer', 19990),
 ('P-004', 'Monitor 24"', 129990),
 ('P-005', 'Cable USB-C', 4990);
