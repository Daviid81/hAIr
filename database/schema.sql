-- hAIr initial schema, version 1. Apply manually to a new MySQL 8 database.
CREATE DATABASE IF NOT EXISTS hAIr
    CHARACTER SET utf8mb4
    COLLATE utf8mb4_0900_bin;

USE hAIr;

CREATE TABLE schema_version (
    version INT UNSIGNED NOT NULL,
    description VARCHAR(255) NOT NULL,
    applied_at DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP,
    PRIMARY KEY (version)
) ENGINE=InnoDB;

CREATE TABLE usuario (
    id BIGINT NOT NULL AUTO_INCREMENT,
    firebase_uid VARCHAR(128) CHARACTER SET utf8mb4 COLLATE utf8mb4_0900_bin NOT NULL,
    nombre VARCHAR(100) NOT NULL,
    apellidos VARCHAR(150) NOT NULL,
    email VARCHAR(254) CHARACTER SET utf8mb4 COLLATE utf8mb4_0900_bin NOT NULL,
    telefono VARCHAR(20) NULL,
    rol ENUM('CLIENTE', 'ADMIN') NOT NULL DEFAULT 'CLIENTE',
    estado ENUM('PENDIENTE', 'ACTIVO', 'INACTIVO') NOT NULL DEFAULT 'PENDIENTE',
    email_no_inactivo VARBINARY(1016)
        GENERATED ALWAYS AS (
            CASE
                WHEN estado IN ('PENDIENTE', 'ACTIVO') THEN CONVERT(email USING binary)
                ELSE NULL
            END
        ) STORED,
    created_at DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP,
    updated_at DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP,
    PRIMARY KEY (id),
    CONSTRAINT uq_usuario_firebase_uid UNIQUE (firebase_uid),
    UNIQUE KEY uq_usuario_id_firebase_uid (id, firebase_uid),
    UNIQUE KEY uq_usuario_id_email (id, email),
    CONSTRAINT uq_usuario_email_no_inactivo UNIQUE (email_no_inactivo),
    CONSTRAINT chk_usuario_email_no_vacio CHECK (CHAR_LENGTH(email) BETWEEN 1 AND 254),
    INDEX idx_usuario_estado (estado)
) ENGINE=InnoDB
  DEFAULT CHARACTER SET utf8mb4
  COLLATE utf8mb4_0900_bin;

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

CREATE TABLE archivo_bloqueo (
    id BIGINT NOT NULL AUTO_INCREMENT,
    admin_id BIGINT NOT NULL,
    nombre_original VARCHAR(255) NOT NULL,
    nombre_almacenado VARCHAR(255) NOT NULL,
    tamano_bytes BIGINT UNSIGNED NOT NULL,
    hash_sha256 CHAR(64) NOT NULL,
    mes TINYINT UNSIGNED NOT NULL,
    anio SMALLINT UNSIGNED NOT NULL,
    dias_importados SMALLINT UNSIGNED NOT NULL DEFAULT 0,
    created_at DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP,
    PRIMARY KEY (id),
    INDEX idx_archivo_bloqueo_mes_anio (mes, anio),
    INDEX idx_archivo_bloqueo_admin (admin_id),
    CONSTRAINT fk_archivo_admin
        FOREIGN KEY (admin_id) REFERENCES usuario(id)
        ON DELETE RESTRICT,
    CONSTRAINT chk_archivo_mes CHECK (mes BETWEEN 1 AND 12)
) ENGINE=InnoDB;

CREATE TABLE dia_bloqueado (
    id BIGINT NOT NULL AUTO_INCREMENT,
    fecha DATE NOT NULL,
    motivo VARCHAR(255) NULL,
    archivo_id BIGINT NULL,
    created_at DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP,
    PRIMARY KEY (id),
    UNIQUE KEY uq_dia_bloqueado_fecha (fecha),
    INDEX idx_dia_bloqueado_archivo (archivo_id),
    CONSTRAINT fk_dia_archivo
        FOREIGN KEY (archivo_id) REFERENCES archivo_bloqueo(id)
        ON DELETE RESTRICT
) ENGINE=InnoDB;

CREATE TABLE agenda_dia_lock (
    fecha DATE NOT NULL,
    created_at DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP,
    PRIMARY KEY (fecha)
) ENGINE=InnoDB;

CREATE TABLE cita (
    id BIGINT NOT NULL AUTO_INCREMENT,
    usuario_id BIGINT NOT NULL,
    inicio DATETIME NOT NULL,
    fin DATETIME NOT NULL,
    estado ENUM('CONFIRMADA', 'CANCELADA') NOT NULL DEFAULT 'CONFIRMADA',
    created_at DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP,
    updated_at DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP,
    PRIMARY KEY (id),
    INDEX idx_cita_inicio_estado (inicio, estado),
    INDEX idx_cita_usuario_estado_inicio (usuario_id, estado, inicio),
    CONSTRAINT fk_cita_usuario
        FOREIGN KEY (usuario_id) REFERENCES usuario(id)
        ON DELETE RESTRICT,
    CONSTRAINT chk_cita_fechas CHECK (fin > inicio)
) ENGINE=InnoDB;

CREATE TABLE bloqueo_horario (
    id BIGINT NOT NULL AUTO_INCREMENT,
    fecha DATE NOT NULL,
    hora_inicio TIME NOT NULL,
    hora_fin TIME NOT NULL,
    motivo VARCHAR(255) NULL,
    created_at DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP,
    PRIMARY KEY (id),
    INDEX idx_bloqueo_fecha (fecha),
    CONSTRAINT chk_bloqueo_horario CHECK (hora_fin > hora_inicio)
) ENGINE=InnoDB;

CREATE TABLE confirmacion_pendiente (
    id CHAR(36) NOT NULL,
    usuario_id BIGINT NOT NULL,
    tipo ENUM('RESERVA', 'CANCELACION') NOT NULL,
    payload_json JSON NOT NULL,
    expira_en DATETIME NOT NULL,
    usada BOOLEAN NOT NULL DEFAULT FALSE,
    PRIMARY KEY (id),
    INDEX idx_confirmacion_expira (expira_en),
    INDEX idx_confirmacion_usuario (usuario_id),
    CONSTRAINT fk_confirmacion_usuario
        FOREIGN KEY (usuario_id) REFERENCES usuario(id)
        ON DELETE RESTRICT
) ENGINE=InnoDB;

CREATE TABLE estadistica_citas (
    id_estadistica BIGINT NOT NULL AUTO_INCREMENT,
    fecha_inicio DATE NOT NULL,
    fecha_fin DATE NOT NULL,
    total_clientes INT NOT NULL DEFAULT 0,
    nuevos_usuarios INT NOT NULL DEFAULT 0,
    dinero_ganado DECIMAL(10,2) NOT NULL DEFAULT 0.00,
    hora_mas_citas VARCHAR(20) NULL,
    dia_mas_citas VARCHAR(15) NULL,
    PRIMARY KEY (id_estadistica),
    UNIQUE KEY uq_estadistica_fechas (fecha_inicio, fecha_fin),
    CONSTRAINT chk_estadistica_fechas CHECK (fecha_fin >= fecha_inicio)
) ENGINE=InnoDB;

INSERT INTO schema_version (version, description)
VALUES (1, 'Initial hAIr schema with Firebase identity and email reservations');
