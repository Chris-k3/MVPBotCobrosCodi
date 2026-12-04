# Probar CoDi real con Pey hoy (cuenta de prueba)

Pey te dio una CLABE de prueba que se activa al instante. Úsala mientras se activa tu cuenta de BBVA, Banorte, Santander o Citibanamex.

**Regla de oro:** lo que se pague a esa cuenta **no se devuelve**. Solo cobra **$0.01 MXN**. El script de prueba tiene el monto fijo en $0.01.

La CLABE **no va en el código**. Solo se registra en el portal de Pey. Nuestro código usa el *id* que Pey le asigna a la cuenta, y lo lee de una variable de entorno.

## 1. En el portal de Pey (portal.pey.mx), desde la computadora

1. **Registra la cuenta bancaria:** en la sección de cuentas bancarias, da de alta la CLABE de prueba y el nombre del titular, tal como vienen en el correo de Pey.
2. **Revisa que la cuenta diga CoDi activo** (`codiStatus: ACTIVE`). Con esta cuenta debería ser inmediato.
3. **Copia el id de la cuenta** que muestra el portal. Es un código tipo `01J...`, no la CLABE. Ese valor va en `PEY_BANK_ACCOUNT_ID`.
   - Si solo tienes esa cuenta registrada, puedes dejar la variable vacía.
4. **Crea una API key** en la sección de desarrolladores o API keys. Cópiala una sola vez y guárdala en un lugar seguro. Nunca la pegues en el código, en el chat ni en el repo.
5. **El webhook** déjalo para el paso 3. Necesita una URL pública de la app.

## 2. Prueba rápida sin la app (5 minutos)

Esta prueba confirma que la API key, la cuenta y CoDi funcionan, antes de meter WhatsApp de por medio.

Necesitas una terminal con `curl` y `python3` (Mac o Linux; en Windows usa WSL o Git Bash).

```bash
export PEY_API_KEY=...            # tu API key
export PEY_BANK_ACCOUNT_ID=...    # opcional, el id 01J... de la cuenta
bash docs/pey-prueba-1-centavo.sh 55XXXXXXXX   # tu celular, 10 dígitos
```

Qué debe pasar:

1. Te llega una notificación CoDi de **$0.01** en la app de tu banco. Tu banco también debe tener CoDi; los mismos de arriba funcionan.
2. La aceptas.
3. El script muestra `status=PAID` y "✅ Pago recibido".

Si Pey responde con error, el script muestra el mensaje. Los más probables:

- **401**: la API key está mal.
- **Cuenta no activa**: falta el paso 1.2.
- **Banco sin CoDi**: el celular que paga no tiene CoDi en su banco.

## 3. Prueba con la app completa (el flujo del video)

Variables de entorno. Están en `application.yml` con valores vacíos por defecto, así que no hace falta editarlo:

```bash
export PEY_MODO=REAL
export PEY_API_KEY=...
export PEY_BANK_ACCOUNT_ID=...      # opcional
export PEY_WEBHOOK_SECRET=whsec_... # lo da Pey al registrar el webhook
```

Pasos:

1. Publica la app en una URL pública (el despliegue de la demo, o `ngrok http 8080` para probar).
2. En el portal de Pey registra el webhook `https://TU-URL/api/webhook/pey` y copia el secreto `whsec_...` en `PEY_WEBHOOK_SECRET`.
   - En modo REAL, **sin ese secreto se rechazan todos los webhooks**.
   - Aun así, la consulta de respaldo detecta el pago en menos de 1 minuto.
3. Arranca la app y escribe por WhatsApp:
   *"Consulta de prueba de Juan Pérez, limpieza de **0.01** con el Dr. Roberto, tel 55XXXXXXXX"*
4. Toca **💸 Cobrar por CoDi** y paga desde el celular.
5. Revisa que lleguen el aviso de pago y la comisión, y escribe **"corte"**.

Los endpoints `/api/demo/...` solo existen en modo SIMULADO. En REAL no se exponen.

**Revisa el primer webhook real en el log** (la línea `Webhook de Pey recibido`). Si el formato no coincide con lo que espera el parser, pásamelo y lo ajusto. El pago se registra de todos modos por la consulta de respaldo.

## 4. Qué falta y quién lo hace

| Falta | Quién |
|---|---|
| Registrar la CLABE de prueba en el portal y copiar el id de la cuenta | chris |
| Crear la API key | chris |
| Correr el script de $0.01 y confirmar PAID | chris (yo no hago llamadas reales sin que me compartas la key de forma segura) |
| URL pública + webhook + secreto | chris o yo, según dónde se despliegue |
| Ajustar el parser al formato real del webhook, si hace falta | yo, con el log del primer webhook |
| Para el video: cambiar a tu cuenta propia cuando Pey la active | chris |
