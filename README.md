# DentalFinanceBot · Cobros CoDi por WhatsApp

Bot de WhatsApp para clínicas dentales: el doctor dicta por voz o texto el tratamiento, el bot cobra al paciente por **CoDi** con la API de [Pey](https://docs.pey.mx/docs/api/codi-api/), calcula la comisión del doctor al recibir el pago y arma el corte de caja diario.

Proyecto para el Hackatón México (Pey).

## Stack

Java 21 · Spring Boot 3.3 · PostgreSQL 16 + Flyway · WhatsApp Cloud API · Gemini 2.5 Flash · Pey CoDi API.

## Integración con Pey

| Qué | Endpoint de Pey | Dónde en el código |
|---|---|---|
| Cobro al celular del paciente | `POST /codi/pn` → `{transactionId, codiId}` | `service/pey/PeyHttpGateway` |
| QR (si el push falla o no hay teléfono) | `POST /codi/qr` → `{id, qrString, qrImage}` | `service/pey/PeyHttpGateway` |
| Estado de un cobro push | `GET /transaction/{id}` | consulta de respaldo cada 60 s |
| Pagos de un QR | `GET /transaction/codi/qr/{idc}` | consulta de respaldo cada 60 s |
| Pago recibido | Webhook `codi.pn.payment_received` / `codi.qr.payment_received` en `POST /api/webhook/pey` | `controller/PeyWebhookController`, `service/cobros/ConciliacionCodiService` |
| Firma del webhook | Standard Webhooks (`webhook-id`, `webhook-timestamp`, `webhook-signature: v1,…`, secreto `whsec_…`) | `service/pey/StandardWebhookVerifier` |

Reglas de la API que respeta el código: `amount` en pesos (decimal), `concept` máximo 40 caracteres, `numRef` de 1 a 7 dígitos, `expiration` mínimo 360 s, `phoneNumber` de 10 dígitos, errores `{"error":{"type","message","requestId"}}`.

El webhook nunca se cree a ciegas: antes de registrar un pago se confirma con `GET /transaction/{id}`.

## Correr en local

```bash
docker compose up -d            # PostgreSQL
cp .env.example .env            # llena los valores; la app lo lee sola (no se sube al repo)
mvn spring-boot:run
mvn test                        # 62 pruebas
```

Con `PEY_MODO=SIMULADO` (por defecto) no se llama a Pey y existen los endpoints de demo `/api/demo/cobros`. Con `PEY_MODO=REAL` se cobra de verdad.

## Probar CoDi real con $0.01

Pey no tiene sandbox. Solo prueba con **$0.01 MXN**: lo que se paga a la cuenta de prueba no se devuelve.

```bash
export PEY_API_KEY=...          # nunca en un archivo del repo
bash docs/pey-prueba-1-centavo.sh 55XXXXXXXX
```

Más detalle en [`docs/PRUEBA_PEY_REAL.md`](docs/PRUEBA_PEY_REAL.md) y [`docs/INTEGRACION_CODI.md`](docs/INTEGRACION_CODI.md).

## Antes de la prueba real (cuenta CoDi)

Pey responde `INVALID_STATE: API key does not have CoDi enabled` mientras la cuenta bancaria no esté **Activa**. Una cuenta nueva puede tardar hasta 5 días hábiles. Cuando esté activa:

1. En el portal de Pey, en "Editar API Key", elige esa cuenta en "Cuenta Bancaria" y guarda (no hace falta rotar la key).
2. Pon `PEY_MODO=REAL` y reinicia la app.
3. Cobra solo $0.01.

Mientras tanto, `PEY_MODO=SIMULADO` permite ver todo el flujo (cobro, aviso de pago, comisión y corte) sin mover dinero.

## Variables de entorno

Todas en [`.env.example`](.env.example). Ninguna llave va en el código.

## Seguridad

- La API key de Pey, el secreto del webhook y las llaves de WhatsApp y Gemini solo van en variables de entorno.
- Una llave de Gemini estuvo escrita en el `application.yml` original. Ya se quitó de aquí, pero hay que **rotarla** en Google AI Studio.
- Los datos de la clínica, doctores y pacientes en `V2__seed_demo_data.sql` son ficticios.
