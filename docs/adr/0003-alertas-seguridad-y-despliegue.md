# ADR-0003: Alertas, seguridad y despliegue

- **Estado:** Aceptado · **Fecha:** 2026-12-20

Agrupa las decisiones operativas: el canal de alertas al equipo médico (RF-06, requisito abierto), la autenticación de los endpoints y la plataforma de despliegue en Azure.

## 1. Alertas de escalamiento por SSE y webhook configurable (RF-06)

### Contexto

El RF-06 pide alertar al equipo médico cuando un paciente es escalado, sin especificar canal, formato ni tecnología. Supuestos sobre el contexto de VidaCruz:

- Las 12 salas de urgencias tienen pantallas o estaciones de enfermería y médicos con chat corporativo (Teams o Slack) en el celular.
- Un paciente escalado es crítico en el tiempo: la alerta debe llegar en segundos y no puede perderse por la caída de un canal.
- No hay frontend en el alcance, pero sí puede haber clientes que consuman un stream.

### Decisión

Las alertas viven en `ms-asistente` como un **consumer group propio** (`asistente-alertas`) sobre `triaje.eventos`, que filtra `paciente_escalado`. Se entregan por dos canales complementarios:

1. **Server-Sent Events (`GET /alertas/stream`):** canal en tiempo real para tableros de sala y estaciones de enfermería. Es nativo de WebFlux (`Flux<ServerSentEvent>` sobre un `Sinks.many().multicast().directBestEffort()` con buffer acotado por cliente), funciona sobre HTTP estándar (pasa por el ingress de Azure) y no requiere infraestructura adicional. Los clientes pueden pedir el replay de las alertas recientes con el header `Last-Event-ID` (las últimas 50 se guardan en Redis).
2. **Webhook saliente configurable (`ALERTAS_WEBHOOK_URL`):** un POST JSON a un *Incoming Webhook* de Teams, Slack o Discord, para notificar a los médicos en el celular. Si la variable está vacía, el canal se desactiva. Tiene retry con backoff y circuit breaker propio. Si después de los reintentos sigue fallando, se registra el error y la métrica `asistente_alertas_webhook_total{resultado="error"}`, y la alerta igual se entrega por SSE y queda en el historial: una falla del canal externo no bloquea la partición ni las demás alertas.

Mensaje (los dos canales): `pacienteId`, `nivel`, `slaMinutos`, `minutosEsperando`, `fechaEscalamiento` y un texto legible: *"ALERTA: paciente CRITICO esperando 6.0 min (SLA 5 min). ID 6f1c..."*. **No incluye el nombre** del paciente, para no enviar datos sensibles a canales externos.

Deduplicación por `eventId` (clave Redis con TTL de 24 h), para no alertar dos veces ante una re-entrega. La marca se escribe **después** de notificar: si el proceso cae a mitad de camino, el evento se reprocesa (prefiere duplicar a perder una alerta clínica). El SSE envía un comentario de *keep-alive* cada 15 s para que el ingress no corte la conexión inactiva.

**Escala horizontal:** cada réplica difunde a sus propios clientes SSE; el consumer group `asistente-alertas` reparte las particiones, así que con varias réplicas un cliente solo vería las alertas de las particiones de su réplica. Para producción multi-réplica: un consumer group por réplica (grupo con sufijo del pod) o Redis Pub/Sub como bus de difusión. El despliegue actual usa una réplica.

### Consecuencias

**A favor**

- Tiempo real y sin infraestructura extra.
- El triaje no conoce los canales: agregar SMS o email solo implica otro adaptador del puerto `NotificadorExterno`.

**En contra**

- SSE no garantiza la entrega a un cliente desconectado más allá del replay corto. Para garantía fuerte está el webhook o, en el futuro, push móvil con acuse.
- El webhook de Teams o Slack depende de un tercero (está aislado por el circuit breaker).

### Alternativas descartadas

- **Email o SMS (SendGrid, Azure Communication Services):** demasiada latencia y costo, y requieren cuentas externas.
- **WebSocket:** bidireccional, algo innecesario. SSE es más simple y reconecta automáticamente.
- **Microservicio de notificaciones aparte:** ver [ADR-0001](0001-arquitectura-y-eventos.md), sección 1.

## 2. Autenticación por API key

### Contexto

Se pide autenticación básica en los endpoints (JWT o API key, a elección), ninguna credencial en el código y validación de entradas. No hay frontend ni proveedor de identidad en el alcance.

### Decisión

- Header `X-API-Key`, validado por un `AuthenticationWebFilter` de Spring Security WebFlux.
- Las claves se cargan desde variables de entorno (`TRIAGE_API_KEYS`, `ASISTENTE_API_KEYS`), que pueden contener varias claves separadas por comas para permitir la rotación sin downtime. En memoria solo se guarda su hash SHA-256 y se comparan en tiempo constante (`MessageDigest.isEqual`, recorriendo todas las claves). Mínimo 8 caracteres; una configuración inválida (rol desconocido, clave sin rol) impide arrancar.
- Roles por clave (`ENFERMERIA`, `MEDICO`, `ADMIN`) con el formato `clave:ROL`:

| Operación | ENFERMERIA | MEDICO | ADMIN |
| :--- | :---: | :---: | :---: |
| `POST /triage/pacientes` | Sí | No | Sí |
| `PATCH /triage/pacientes/{id}/estado` | Sí | Sí | Sí |
| `GET /triage/pacientes/**` (incluye auditoría) | Sí | Sí | Sí |
| `GET /triage/reportes/operacion` | No | No | Sí |
| `POST /asistente/consulta` | No | Sí | Sí |
| `GET /asistente/estado-urgencias` | Sí | Sí | Sí |
| `GET /alertas/stream` | Sí | Sí | Sí |
| `/actuator/**` (salvo health) | No | No | Sí |

- Excepción: en `/alertas/stream` la clave puede llegar también como query param `apiKey`, porque el `EventSource` de los navegadores no permite enviar headers. En el resto de rutas solo se acepta el header, para que la clave no quede en logs de acceso.
- Rutas públicas: `/actuator/health/**`, necesarias para las probes.
- `401` sin clave o con clave inválida; `403` si el rol no alcanza.
- En Azure, las claves y `GEMINI_API_KEY` son *secrets* de Container Apps. En Kubernetes van como `Secret`. `.env.example` solo tiene valores de ejemplo.

### Consecuencias

**A favor**

- Simple de probar (Postman o curl) y sin dependencia de un IdP.

**En contra**

- No hay identidad individual del usuario: el principal es un identificador no secreto de la clave (`key-` + 8 caracteres de su hash). La auditoría clínica no registra el actor; con JWT se agregaría el usuario a cada entrada.
- Las claves estáticas son menos seguras que tokens de corta vida.

### Evolución

Migrar a JWT emitido por **Microsoft Entra ID** (Spring Security OAuth2 Resource Server). Solo cambia la configuración del filtro: los casos de uso no se ven afectados.

## 3. Despliegue en Azure Container Apps, optimizado para la capa gratuita

### Contexto

Se necesita desplegar en Azure (AKS o Azure Container Apps) PostgreSQL, Kafka, Redis y los dos servicios, con URL pública y al menor costo posible.

### Decisión

| Componente | Servicio Azure | Costo estimado |
| :--- | :--- | :--- |
| Orquestación | **Azure Container Apps** (environment Consumption) | Cuota gratis mensual: 180k vCPU-s, 360k GiB-s, 2M requests |
| Red | VNet con subred /23 delegada al environment (workload profiles, perfil Consumption) | Gratis |
| ms-triage | Container App, ingress HTTPS externo, 0,5 vCPU / 1 GiB, 1 a 2 réplicas (el scheduler de SLA debe correr) | Parte dentro de la cuota |
| ms-asistente | Container App, ingress HTTPS externo, 0,5 vCPU / 1 GiB, exactamente 1 réplica (consumidor Kafka y canal SSE en memoria) | Parte dentro de la cuota |
| PostgreSQL | **Azure Database for PostgreSQL Flexible Server B1ms**, 32 GB | **Gratis 12 meses** (750 h/mes) |
| Kafka | Container App `apache/kafka` (KRaft, 1 nodo, 0,5 vCPU / 1 GiB), ingress TCP interno | Consume vCPU fuera de la cuota |
| Redis | Container App `redis:7-alpine` con contraseña (0,25 vCPU / 0,5 GiB), ingress TCP interno | Bajo |
| Imágenes | **Azure Container Registry Basic**; Kafka y Redis se importan con `az acr import` | ~USD 5/mes |
| Logs | Log Analytics (límite diario de 1 GB) | 5 GB/mes gratis |

**Región: Central US**, por disponibilidad de PostgreSQL Flexible B1ms en la suscripción usada.

**Costo.** Kafka y las dos JVM deben quedar encendidos todo el tiempo:
- 1,75 vCPU y 3,5 GiB activos 24/7 cuestan unos **USD 4,5 por día (~USD 130 al mes)**, menos la cuota gratuita. La tarifa reducida de réplica inactiva casi no aplica, porque los consumidores Kafka y los schedulers mantienen algo de CPU.
- `deploy/azure/apagar.ps1` desactiva las revisiones y detiene PostgreSQL cuando el entorno no se usa; con `-Encender` se revierte.

**Implementación**

- **IaC:** `deploy/azure/main.bicep`, ejecutado por `deploy/azure/desplegar.ps1`. Los *secrets* se pasan como parámetros `@secure()` mediante un archivo temporal y quedan como *secrets* de Container Apps. Las imágenes se descargan del ACR con una identidad administrada con rol AcrPull, sin credenciales.
- **Red:** el ingress TCP (Kafka, Redis) exige un environment con VNet propia. PostgreSQL usa acceso público restringido a servicios de Azure, con TLS obligatorio (`DB_SSL_MODE=require`). En producción se usaría integración por VNet con zona DNS privada.
- **Manifests de Kubernetes** (`deploy/k8s/`): Deployment, Service, liveness y readiness probes, requests/limits, ConfigMap y plantilla de Secret. Son una alternativa portable para AKS; el despliegue real es en ACA. Las probes de ACA se configuran con los mismos endpoints.
- **CI/CD:** GitHub Actions. En PR se compila y se corren los tests (Testcontainers). En `main`, se construyen las imágenes, se suben al ACR etiquetadas con el SHA del commit y se ejecuta `az containerapp update` con una identidad federada por OIDC (sin secreto de larga vida). Se usa ACR y no GHCR porque los paquetes de GHCR son privados por defecto y Container Apps necesitaría un token personal de GitHub para descargarlos.

### Consecuencias

**A favor**

- HTTPS y DNS públicos sin configurar ingress ni certificados. Las probes y el escalado vienen de forma nativa.
- PostgreSQL gestionado y gratuito durante 12 meses.

**En contra**

- Kafka y Redis en contenedor no tienen alta disponibilidad ni persistencia garantizada: si se reinician, se pierden mensajes no consumidos (el outbox reenvía lo pendiente) y la vista de Redis, que vuelve a llenarse con los eventos siguientes. En Azure no hay `kafka-init`: el broker crea los topics al primer uso, con 3 particiones. Es aceptable para este alcance; en producción se usarían Event Hubs Standard/Premium y Azure Cache for Redis.

**Riesgos**

- Validado: el ingress TCP interno de ACA (Kafka 9092, Redis 6379) funciona con VNet propia. **Plan B** si dejara de servir: Event Hubs Standard (compatible con Kafka, ~USD 22/mes), solo con cambio de configuración (`bootstrap-servers` + SASL).

### Alternativas descartadas

- **AKS:** el plano de control Free es gratis, pero los nodos (VMs) no. Además requiere configurar ingress y certificados. Es más caro y lento de montar.
- **Event Hubs como opción por defecto:** el tier Basic no soporta el protocolo Kafka y el Standard tiene costo fijo.
- **Azure Cache for Redis:** no tiene tier gratuito (C0 cuesta ~USD 16/mes).
- **Una sola VM con docker-compose:** la VM gratuita (B1s, 1 GB) no alcanza para dos JVM + Kafka + PostgreSQL, y no demuestra la orquestación pedida.
