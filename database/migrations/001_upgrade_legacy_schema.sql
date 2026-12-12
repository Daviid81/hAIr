-- Upgrade the pre-versioned local schema used by earlier hAIr builds.
-- Run only when the database has usuario.activo and does not have schema_version.
CREATE TABLE schema_version (
    version INT UNSIGNED NOT NULL,
    description VARCHAR(255) NOT NULL,
    applied_at DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP,
    PRIMARY KEY (version)
) ENGINE=InnoDB;

ALTER TABLE cita DROP FOREIGN KEY fk_cita_usuario;
ALTER TABLE archivo_bloqueo DROP FOREIGN KEY fk_archivo_admin;
ALTER TABLE dia_bloqueado DROP FOREIGN KEY fk_dia_archivo;
ALTER TABLE confirmacion_pendiente DROP FOREIGN KEY fk_confirmacion_usuario;

ALTER TABLE usuario
    ADD COLUMN estado ENUM('PENDIENTE', 'ACTIVO', 'INACTIVO') NOT NULL DEFAULT 'PENDIENTE'
        AFTER rol,
    ADD COLUMN updated_at DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP
        ON UPDATE CURRENT_TIMESTAMP;

UPDATE usuario
SET estado = CASE WHEN activo = 1 THEN 'ACTIVO' ELSE 'INACTIVO' END;

ALTER TABLE usuario
    DROP INDEX firebase_uid,
    DROP INDEX email,
    MODIFY COLUMN id BIGINT NOT NULL AUTO_INCREMENT,
    MODIFY COLUMN firebase_uid VARCHAR(128)
        CHARACTER SET utf8mb4 COLLATE utf8mb4_0900_bin NOT NULL,
    MODIFY COLUMN email VARCHAR(254)
        CHARACTER SET utf8mb4 COLLATE utf8mb4_0900_bin NOT NULL,
    DROP COLUMN activo,
    ADD COLUMN email_no_inactivo VARBINARY(1016)
        GENERATED ALWAYS AS (
            CASE
                WHEN estado IN ('PENDIENTE', 'ACTIVO') THEN CONVERT(email USING binary)
                ELSE NULL
            END
        ) STORED,
    ADD UNIQUE KEY uq_usuario_firebase_uid (firebase_uid),
    ADD UNIQUE KEY uq_usuario_id_firebase_uid (id, firebase_uid),
    ADD UNIQUE KEY uq_usuario_id_email (id, email),
    ADD UNIQUE KEY uq_usuario_email_no_inactivo (email_no_inactivo),
    ADD INDEX idx_usuario_estado (estado);

ALTER TABLE cita
    MODIFY COLUMN id BIGINT NOT NULL AUTO_INCREMENT,
    MODIFY COLUMN usuario_id BIGINT NOT NULL,
    ADD INDEX idx_cita_usuario_estado_inicio (usuario_id, estado, inicio);

ALTER TABLE archivo_bloqueo
    DROP INDEX mes,
    RENAME INDEX fk_archivo_admin TO idx_archivo_bloqueo_admin,
    MODIFY COLUMN id BIGINT NOT NULL AUTO_INCREMENT,
    MODIFY COLUMN admin_id BIGINT NOT NULL,
    ADD INDEX idx_archivo_bloqueo_mes_anio (mes, anio);

ALTER TABLE dia_bloqueado
    RENAME INDEX fk_dia_archivo TO idx_dia_bloqueado_archivo,
    MODIFY COLUMN id BIGINT NOT NULL AUTO_INCREMENT,
    MODIFY COLUMN archivo_id BIGINT NULL;

ALTER TABLE bloqueo_horario
    MODIFY COLUMN id BIGINT NOT NULL AUTO_INCREMENT;

ALTER TABLE confirmacion_pendiente
    RENAME INDEX fk_confirmacion_usuario TO idx_confirmacion_usuario,
    MODIFY COLUMN usuario_id BIGINT NOT NULL;

ALTER TABLE estadistica_citas
    MODIFY COLUMN id_estadistica BIGINT NOT NULL AUTO_INCREMENT;

ALTER TABLE cita
    ADD CONSTRAINT fk_cita_usuario
        FOREIGN KEY (usuario_id) REFERENCES usuario(id) ON DELETE RESTRICT;
ALTER TABLE archivo_bloqueo
    ADD CONSTRAINT fk_archivo_admin
        FOREIGN KEY (admin_id) REFERENCES usuario(id) ON DELETE RESTRICT;
ALTER TABLE dia_bloqueado
    ADD CONSTRAINT fk_dia_archivo
        FOREIGN KEY (archivo_id) REFERENCES archivo_bloqueo(id) ON DELETE RESTRICT;
ALTER TABLE confirmacion_pendiente
    ADD CONSTRAINT fk_confirmacion_usuario
        FOREIGN KEY (usuario_id) REFERENCES usuario(id) ON DELETE RESTRICT;

CREATE TABLE reserva_correo (
    id BIGINT NOT NULL AUTO_INCREMENT,
    email_original VARCHAR(254) CHARACTER SET utf8mb4 COLLATE utf8mb4_0900_bin NOT NULL,
    firebase_uid VARCHAR(128) CHARACTER SET utf8mb4 COLLATE utf8mb4_0900_bin NOT NULL,
    usuario_id BIGINT NOT NULL,
    clave_idempotencia VARCHAR(128)
        CHARACTER SET utf8mb4 COLLATE utf8mb4_0900_bin NOT NULL,
    estado ENUM('RESERVADO', 'ERROR', 'LIBERADO') NOT NULL,
    expira_en DATETIME NOT NULL,
    created_at DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP,
    updated_at DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP,
    PRIMARY KEY (id),
    UNIQUE KEY uq_reserva_correo_id_email_usuario (id, email_original, usuario_id),
    UNIQUE KEY uq_reserva_correo_usuario_idempotencia (usuario_id, clave_idempotencia),
    INDEX idx_reserva_correo_estado_expira (estado, expira_en),
    INDEX idx_reserva_correo_firebase_uid (firebase_uid),
    INDEX idx_reserva_correo_usuario_firebase_uid (usuario_id, firebase_uid),
    CONSTRAINT fk_reserva_correo_usuario_firebase_uid
        FOREIGN KEY (usuario_id, firebase_uid) REFERENCES usuario(id, firebase_uid)
        ON DELETE RESTRICT,
    CONSTRAINT chk_reserva_correo_email_no_vacio
        CHECK (CHAR_LENGTH(email_original) BETWEEN 1 AND 254)
) ENGINE=InnoDB
  DEFAULT CHARACTER SET utf8mb4
  COLLATE utf8mb4_0900_bin;

CREATE TABLE correo_reserva_activa (
    email_original VARCHAR(254) CHARACTER SET utf8mb4 COLLATE utf8mb4_0900_bin NOT NULL,
    email_key VARBINARY(1016)
        GENERATED ALWAYS AS (CONVERT(email_original USING binary)) STORED,
    reserva_id BIGINT NOT NULL,
    usuario_id BIGINT NOT NULL,
    created_at DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP,
    PRIMARY KEY (email_key),
    UNIQUE KEY uq_correo_reserva_activa_reserva (reserva_id),
    INDEX idx_correo_reserva_activa_reserva_email_usuario
        (reserva_id, email_original, usuario_id),
    CONSTRAINT fk_correo_reserva_activa_reserva
        FOREIGN KEY (reserva_id, email_original, usuario_id)
        REFERENCES reserva_correo(id, email_original, usuario_id)
        ON DELETE RESTRICT,
    CONSTRAINT fk_correo_reserva_activa_usuario_email
        FOREIGN KEY (usuario_id, email_original) REFERENCES usuario(id, email)
        ON DELETE RESTRICT
) ENGINE=InnoDB;

CREATE TABLE agenda_dia_lock (
    fecha DATE NOT NULL,
    created_at DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP,
    PRIMARY KEY (fecha)
) ENGINE=InnoDB;

INSERT INTO schema_version (version, description)
VALUES (1, 'Upgrade legacy schema; add email reservations and appointment date locks');
