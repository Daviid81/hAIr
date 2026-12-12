-- Apply manually to the selected application database before deploying account deletion support.
CREATE TABLE IF NOT EXISTS usuario_eliminacion_pendiente (
    id BIGINT NOT NULL AUTO_INCREMENT,
    usuario_id BIGINT NOT NULL,
    firebase_uid VARCHAR(128) CHARACTER SET utf8mb4 COLLATE utf8mb4_0900_bin NULL,
    estado ENUM('PENDIENTE', 'EN_PROCESO', 'COMPLETADA') NOT NULL DEFAULT 'PENDIENTE',
    intentos INT UNSIGNED NOT NULL DEFAULT 0,
    proximo_intento_en DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP,
    lease_token CHAR(36) CHARACTER SET ascii COLLATE ascii_bin NULL,
    lease_hasta DATETIME NULL,
    ultimo_error VARCHAR(1000) NULL,
    solicitada_en DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP,
    completada_en DATETIME NULL,
    updated_at DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP,
    PRIMARY KEY (id),
    UNIQUE KEY uq_usuario_eliminacion_pendiente_usuario (usuario_id),
    INDEX idx_usuario_eliminacion_pendiente_proceso
        (estado, proximo_intento_en, lease_hasta, id),
    CONSTRAINT fk_usuario_eliminacion_pendiente_usuario
        FOREIGN KEY (usuario_id) REFERENCES usuario(id)
        ON DELETE RESTRICT
) ENGINE=InnoDB
  DEFAULT CHARACTER SET utf8mb4
  COLLATE utf8mb4_0900_bin;

INSERT INTO schema_version (version, description)
SELECT 2, 'Durable Firebase account deletion outbox with retry leases'
WHERE NOT EXISTS (SELECT 1 FROM schema_version WHERE version = 2);
