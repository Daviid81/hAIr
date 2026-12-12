-- Apply to a schema at version 2 after backing up the database.
-- These tables have no active application flow or DAO.
DROP TABLE IF EXISTS confirmacion_pendiente;
DROP TABLE IF EXISTS estadistica_citas;

INSERT INTO schema_version (version, description)
VALUES (3, 'Remove unused confirmation and statistics tables');
