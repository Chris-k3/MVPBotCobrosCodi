# Integración CoDi (Pey) · cobros, comisiones y corte de caja

Fecha: 3 dic 2026. Base: copia del proyecto en Drive (snapshot del 21 oct).
No incluye agenda de citas.

## 1. Qué hace

1. **Cobrar por voz o texto.** El doctor manda por WhatsApp: *"Consulta finalizada de Juan Pérez, endodoncia de 2500 con el Dr. Roberto, tel 4421234567"*.
   Gemini interpreta la intención, se pre-registra el movimiento con método `CODI` y aparece el botón **💸 Cobrar por CoDi**.
2. **Envío del cobro.** Al tocar el botón se confirma el lote y se manda la solicitud CoDi al celular del paciente (`POST /codi/pn`).
   Si Pey rechaza el push, se genera un **QR** (`POST /codi/qr`) y se envía como imagen.
3. **Pago recibido.** Se detecta por dos vías:
   - el webhook firmado `POST /api/webhook/pey` (eventos `codi.pn.payment_received` y `codi.qr.payment_received`), que siempre se confirma contra `GET /transaction/{transactionId}`;
   - la consulta de respaldo cada 60 s: `GET /transaction/{id}` para push y `GET /transaction/codi/qr/{idc}` para QR.
   Se registra el pago (idempotente), se calcula la **comisión del doctor** y se le avisa por WhatsApp junto con lo que lleva hoy.
4. **Corte de caja diario.** Incluye:
   - CoDi, efectivo, transferencia y tarjeta;
   - comisiones por doctor y utilidad neta;
   - pendientes por cobrar;
   - **ahorro estimado vs terminal** (3.5 % configurable).
5. **Recuperación.** Si un cobro expira, la clínica recibe los botones **Reenviar** y **Mostrar QR**.
   También funciona por voz: *"reenvíale el cobro a Juan Pérez"*. El máximo es de 3 intentos.
6. **Extras:**
   - Parcialidades: *"cóbrale 1000 de anticipo"*, y después *"cóbrale el saldo a Ana"*. La comisión se devenga proporcional a lo pagado.
   - *"¿Cuánto llevo hoy?"*: el doctor recibe su comisión del día (se le reconoce por su teléfono) y la recepción recibe el total de la clínica.
   - Comandos rápidos sin Gemini: `corte`, `comisiones`, `pendientes`, `¿cuánto llevo hoy?`.

## 2. Archivos

### Nuevos (copiar tal cual)

| Archivo | Para qué |
|---|---|
| `db/migration/V3__cobros_codi.sql` | Agrega `CODI` al check de método de pago y `especialistas.telefono`, y crea las tablas `cobros_codi` y `webhooks_pey_procesados` |
| `config/PeyProperties.java`, `config/CobrosConfig.java` | Configuración `app.pey.*` y el reloj en zona CDMX |
| `domain/enums/EstadoCobro.java`, `CanalCobro.java` | Estados del cobro (BORRADOR → ENVIADO → PAGADO / EXPIRADO / FALLIDO / REEMPLAZADO / CANCELADO) y canal (push o QR) |
| `domain/entity/CobroCodi.java`, `WebhookPeyProcesado.java` | Entidades |
| `domain/repository/CobroCodiRepository.java`, `WebhookPeyProcesadoRepository.java` | Repositorios |
| `service/pey/*` | `PasarelaCodi` (interfaz), `PeyHttpGateway` (modo REAL), `PeySimuladoGateway` (modo SIMULADO), `StandardWebhookVerifier`, `PeyApiException` |
| `service/cobros/CobroCodiService.java` | Crea, envía, reenvía, cobra saldo y expira cobros |
| `service/cobros/PagoCodiService.java` | Registra el pago y la comisión (con bloqueo de fila e idempotencia) |
| `service/cobros/ConciliacionCodiService.java` | Webhook, deduplicación y consulta de respaldo |
| `service/cobros/CorteCajaCodiService.java` | Corte, comisiones, pendientes y "cuánto llevo" |
| `service/cobros/NotificadorCobrosService.java` | Avisos por WhatsApp a doctor y clínica |
| `service/cobros/CobrosAsistenteService.java`, `GeminiIntencionService.java` | Interpretación de mensajes y flujo de botones |
| `service/cobros/WhatsAppCobrosMessenger.java`, `Dinero.java` | Botones, imagen QR y formato de dinero y teléfonos |
| `dto/cobros/*` | `CorteCajaCodiDTO`, `InterpretacionMensajeDTO` |
| `controller/PeyWebhookController.java` | `POST /api/webhook/pey` |
| `controller/DemoCobrosController.java` | Solo en SIMULADO: `/api/demo/cobros`, `/api/demo/cobros/{id}/pagar`, `/api/demo/corte` |
| `scheduler/CobroCodiScheduler.java` | Consulta de respaldo y expiración |
| `src/test/.../service/cobros/*`, `.../service/pey/*` | 40 pruebas nuevas |

### Modificados (cambios mínimos; ver `cambios-archivos-existentes.patch`)

| Archivo | Cambio |
|---|---|
| `domain/enums/MetodoPago.java` | Se agrega `CODI` |
| `domain/entity/Especialista.java` | Campo `telefono` con getter y setter |
| `service/BotOrchestratorService.java` | Nuevo parámetro opcional `CobrosAsistenteService`. Texto, media y botones se delegan al asistente cuando está activo; si es `null` se mantiene el flujo anterior |
| `scheduler/CorteCajaScheduler.java` | Usa `CorteCajaCodiService.calcular(...)`, que ya incluye CoDi |
| `application.yml` | Se agrega el bloque `app.pey` y `app.cobros` (copia de `application-pey-snippet.yml`) |

## 4. Configuración

Variables de entorno (nunca las subas al repo):

| Variable | Valor |
|---|---|
| `PEY_MODO` | `SIMULADO` (por defecto) o `REAL` |
| `PEY_API_KEY` | API key de portal.pey.mx |
| `PEY_WEBHOOK_SECRET` | Secreto `whsec_...` del webhook. En REAL sin secreto se rechaza todo webhook |
| `PEY_BANK_ACCOUNT_ID` | Cuenta con `codiStatus = ACTIVE` (BBVA, Banorte, Santander o Citibanamex; Nu y Mercado Pago no tienen CoDi) |

Pasos:

1. En portal.pey.mx registra el webhook `https://TU-DOMINIO/api/webhook/pey`.
2. Teléfonos de doctores (para avisos y "cuánto llevo"):
   `UPDATE especialistas SET telefono = '5214421112222' WHERE id = 1;`
3. **Ventana de 24 h de WhatsApp:** el aviso al doctor solo llega si escribió al bot en las últimas 24 h. Para la demo, que el doctor mande un "hola" antes. En producción haría falta una plantilla aprobada.
4. Prueba real con $0.01: Pey no tiene sandbox.

## 5. Demo en modo SIMULADO (plan B si el banco no activa CoDi a tiempo)

```bash
# 1. Por WhatsApp: "Consulta finalizada de Juan Pérez, endodoncia de 2500 con el Dr. Roberto, tel 4421234567"
# 2. Tocar "💸 Cobrar por CoDi"
curl localhost:8080/api/demo/cobros                                   # ver cobros
curl -X POST "localhost:8080/api/demo/cobros/1/pagar?viaConsulta=true" # simula que el paciente pagó
curl localhost:8080/api/demo/corte                                    # corte del día
```

Con `viaConsulta=true` el pago lo detecta la consulta de respaldo, igual que en real. Sin ese parámetro se registra al instante.
El corte marca *"Incluye pagos SIMULADOS"* para ser transparentes con el jurado.

Mensajes de voz o texto para el video:

- "Consulta finalizada de Ana López, ortodoncia de 5000 con la Dra. Laura, cóbrale 1000 de anticipo, tel 4429998888"
- "Cóbrale el saldo a Ana López"
- "Reenvíale el cobro a Juan Pérez"
- "¿Cuánto llevo hoy?" / "Corte" / "Comisiones" / "Pendientes"

## 6. Verificación hecha

- `mvn test`: **62 pruebas en verde** (incluye pruebas del cliente HTTP contra los formatos exactos de la doc de Pey).
- Arranque real con PostgreSQL 16: la V3 se aplica, Hibernate valida el esquema y el contexto levanta en SIMULADO.
- Flujo de punta a punta:
  1. Botón `COBRAR_` → cobro ENVIADO por push y transacción CONFIRMADA.
  2. Pago por consulta de respaldo → PAGADO con comisión de $500 (50 % de $1,000).
  3. El pago duplicado se ignora.
  4. El webhook con un cobro inexistente se ignora sin error.
  5. El corte incluye CoDi $1,000, comisión del Dr. Roberto, y un ahorro de $35.

## 7. Pendientes y riesgos

- **Seguridad:** el `application.yml` original tenía una API key de Gemini escrita como valor por defecto. En esta copia se quitó (`${GEMINI_API_KEY:}`), así que hay que definir la variable de entorno. Te recomiendo **rotar esa key** en Google AI Studio, porque ya estuvo en archivos compartidos, y no subirla al repo público del hackatón.
- **Payload del webhook:** alineado con https://docs.pey.mx/docs/webhooks/codi/pn/ y /codi/qr/. El cobro se identifica por `metadata.externalMetadata.cobroId` (lo que mandamos al crear), luego `transactionId` y luego `codiQrId`. Como la API se consulta siempre antes de registrar, un payload falso no puede marcar un pago.
- **Firma:** Standard Webhooks (`webhook-id`, `webhook-timestamp`, `webhook-signature: v1,<base64>`, secreto `whsec_...`). La doc de Pey nombra el estándar pero no repite los nombres de headers; se usan los del estándar. Verifícalo con el primer webhook real en "Webhook Logs" del portal.
- En modo REAL no se probó contra Pey (no hay credenciales ni cuenta activa todavía).
- Los avisos de WhatsApp dependen de la ventana de 24 h (ver arriba).
