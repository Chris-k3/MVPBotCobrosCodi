-- Inserción de 1 clínica demo
INSERT INTO clinicas (id, nombre, whatsapp_phone_id, telefono_dueno, activo, creado_en)
VALUES (1, 'Clínica Dental San Ángel', '109876543210987', '+525512345678', TRUE, CURRENT_TIMESTAMP);

-- Inserción de 1 usuario autorizado
INSERT INTO usuarios_autorizados (id, clinica_id, telefono, nombre, rol, activo)
VALUES (1, 1, '+525512345678', 'Dr. Alejandro Morales', 'DOCTOR', TRUE);

-- Inserción de 2 especialistas demo
-- 1) Dra. Laura con alias "laura", 40.00% y descuenta_laboratorio = true
INSERT INTO especialistas (id, clinica_id, nombre, alias_busqueda, especialidad, porcentaje_comision, descuenta_laboratorio, activo)
VALUES (1, 1, 'Dra. Laura', 'laura', 'Ortodoncia', 40.00, TRUE, TRUE);

-- 2) Dr. Roberto con alias "roberto", 50.00% y descuenta_laboratorio = false
INSERT INTO especialistas (id, clinica_id, nombre, alias_busqueda, especialidad, porcentaje_comision, descuenta_laboratorio, activo)
VALUES (2, 1, 'Dr. Roberto', 'roberto', 'Endodoncia', 50.00, FALSE, TRUE);

-- Ajuste de secuencias para futuras inserciones
SELECT setval('clinicas_id_seq', (SELECT MAX(id) FROM clinicas));
SELECT setval('usuarios_autorizados_id_seq', (SELECT MAX(id) FROM usuarios_autorizados));
SELECT setval('especialistas_id_seq', (SELECT MAX(id) FROM especialistas));
