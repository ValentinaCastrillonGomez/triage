# VidaCruz — Sistema de Triaje Digital con Asistente Clínico

Backend reactivo (Spring Boot 3 + WebFlux + Project Reactor) compuesto por dos microservicios que se integran de forma asíncrona por Kafka:

| Servicio | Responsabilidad | Persistencia |
| :--- | :--- | :--- |
| **ms-triage** | Registro y clasificación automática (RN-01), flujo de estados (RF-02), monitoreo de SLA y escalamiento (RF-03), reporte de operación con SQL avanzado (RF-05), auditoría clínica (RN-04). Publica eventos en `triaje.eventos`. | PostgreSQL (R2DBC) |
| **ms-asistente** | Consulta de protocolos con RAG y anti-alucinación (RF-04 A), vista del estado de la urgencia reconstruida desde Kafka (RF-04 B), alertas de escalamiento al equipo médico (RF-06). | Redis (vista materializada) + vector store en memoria |

---

## 1. Arquitectura

```mermaid
flowchart LR
    subgraph Clientes
        ENF[Enfermería / Recepción]
        MED[Médicos]
    end

    subgraph ms-triage [ms-triage · WebFlux]
        API_T[API REST<br/>/triage/**]
        UC_T[Casos de uso<br/>clasificación · estados · SLA]
        SCH[SLA Scheduler<br/>Flux.interval]
        OUT[Outbox Relay]
    end

    subgraph ms-asistente [ms-asistente · WebFlux]
        API_A[API REST<br/>/asistente/** · /alertas/**]
        RAG[RAG + Guardrails<br/>Spring AI]
        CB{{Resilience4j<br/>Circuit Breaker}}
        CONS[Consumidor Kafka<br/>reactor-kafka]
        ALR[Alertas<br/>SSE + Webhook]
    end

    PG[(PostgreSQL<br/>pacientes · auditoría · outbox)]
    K[[Kafka<br/>triaje.eventos]]
    R[(Redis<br/>vista de urgencias)]
    VS[(Vector store<br/>en memoria)]
    LLM[(Gemini API<br/>chat + embeddings)]
    WH[Webhook externo<br/>Teams / Slack / Discord]

    ENF --> API_T --> UC_T --> PG
    SCH --> UC_T
    PG --> OUT --> K
    K --> CONS --> R
    CONS --> ALR --> WH
    MED --> API_A
    API_A --> R
    API_A --> RAG --> VS
    RAG --> CB --> LLM
    ALR -. SSE .-> MED
```

**Estilo interno:** Arquitectura Hexagonal / Clean Architecture (scaffold de Bancolombia en Gradle), en su variante **reactiva**: los puertos del dominio devuelven `Mono`/`Flux` y el dominio no depende de Spring.

```
ms-triage/
├── applications/app-service        # main, configuración, migraciones Flyway, tests de integración
├── domain/model                    # entidades, value objects, reglas (RN-01, RN-02), puertos (gateways)
├── domain/usecase                  # casos de uso reactivos
└── infrastructure
    ├── entry-points
    │   ├── reactive-web            # controladores WebFlux, errores RFC 7807, seguridad por API key
    │   └── scheduled-jobs          # relay del outbox y monitor de SLA (Flux.interval)
    └── driven-adapters
        ├── r2dbc-postgresql        # repositorios R2DBC, outbox, SQL avanzado del reporte (RF-05)
        ├── kafka-producer          # publicación idempotente (acks=all) con traceparent
        └── metrics-micrometer      # métricas de negocio

ms-asistente/
├── applications/app-service        # main, configuración, corpus de protocolos, tests de integración
├── domain/model                    # fragmentos, guardrail de citas (RN-05), vista de urgencia, puertos
├── domain/usecase                  # consulta RAG, vista de urgencia, alertas
└── infrastructure
    ├── entry-points
    │   ├── reactive-web            # /asistente/**, /alertas/stream (SSE), seguridad
    │   └── kafka-consumer          # reactor-kafka: backpressure, ack manual, DLQ
    └── driven-adapters
        ├── ia-spring-ai            # embeddings, vector store, chat y Resilience4j
        ├── redis-reactive          # vista materializada y deduplicación de alertas
        ├── alertas                 # canal SSE en memoria y webhook
        └── metrics-micrometer
```

ArchUnit (`ArchitectureTest`) verifica en cada build que el dominio no depende de Spring ni de la infraestructura.

### Decisiones clave

| ADR | Decisión | Justificación |
| :--- | :--- | :--- |
| [0001](docs/adr/0001-arquitectura-y-eventos.md) | Dos microservicios hexagonales reactivos, integrados solo por eventos JSON en Kafka con clave `pacienteId` | El triaje no depende del asistente, y la clave garantiza el orden de los eventos de cada paciente |
| [0001](docs/adr/0001-arquitectura-y-eventos.md) | Transactional outbox y escalamiento con un UPDATE condicional | Estado, auditoría y evento se guardan en una sola transacción; el escalamiento ocurre una única vez aunque haya varias réplicas |
| [0002](docs/adr/0002-asistente-ia-rag-y-modo-degradado.md) | RAG con Spring AI, vector store en memoria y guardrails antes y después del LLM | El corpus es pequeño, y ninguna respuesta sale sin una fuente válida recuperada del corpus |
| [0002](docs/adr/0002-asistente-ia-rag-y-modo-degradado.md) | Circuit breaker, timeout y retry sobre el LLM, con `503` explícito | Falla rápido cuando el proveedor cae y no bloquea el event loop |
| [0003](docs/adr/0003-alertas-seguridad-y-despliegue.md) | Alertas por SSE y webhook (Teams, Slack o Discord) | Tiempo real sin infraestructura extra; la caída de un canal no frena al otro |
| [0003](docs/adr/0003-alertas-seguridad-y-despliegue.md) | API key por header con roles | Simple de operar sin un proveedor de identidad; migrable a JWT sin tocar los casos de uso |
| [0003](docs/adr/0003-alertas-seguridad-y-despliegue.md) | Azure Container Apps con PostgreSQL Flexible | HTTPS, probes y escalado nativos, a menor costo que AKS |
| [0004](docs/adr/0004-interpretacion-de-reglas-ambiguas.md) | Interpretación de reglas ambiguas (nivel 5 por coincidencia exacta, `ESCALADO` como flag, alcance del reporte) | Ante la duda se elige la lectura que prioriza la seguridad del paciente |

El contrato de los eventos está en el [ADR-0001](docs/adr/0001-arquitectura-y-eventos.md#contrato-de-eventos).

---

## 2. Tecnologías

| Área | Tecnología |
| :--- | :--- |
| Lenguaje / runtime | Java 21 (Eclipse Temurin) |
| Framework | Spring Boot 3.5, Spring WebFlux, Project Reactor |
| Persistencia | PostgreSQL 16 con **R2DBC** (operación) + Flyway (solo migraciones al arranque) |
| Mensajería | Apache Kafka 3.9 (KRaft), `reactor-kafka` (consumo con backpressure) |
| Vista materializada | Redis 7 (Spring Data Redis Reactive / Lettuce) |
| IA | Spring AI 1.x sobre el endpoint compatible con OpenAI de **Google Gemini** (chat + embeddings), `SimpleVectorStore` |
| Resiliencia | Resilience4j (circuit breaker, time limiter, retry) |
| Observabilidad | Spring Boot Actuator (liveness/readiness), Micrometer + Prometheus, Micrometer Tracing + OpenTelemetry, logs JSON con `traceId` |
| Seguridad | Spring Security WebFlux (API key), Bean Validation |
| Tests | JUnit 5, Reactor `StepVerifier`, Mockito, Testcontainers (PostgreSQL, Kafka, Redis), modelos de IA falsos (`ChatModel`/`EmbeddingModel`), ArchUnit, BlockHound, JaCoCo, Postman/newman |
| Build | Gradle 8 (scaffold Clean Architecture de Bancolombia) |
| Infraestructura | Docker, docker-compose, manifests de Kubernetes, Azure Container Apps, Bicep, ACR, GitHub Actions |

---

## 3. Ejecución local

### Requisitos

- **Docker** con Compose v2 (o Podman 5+, reemplazando `docker` por `podman`).
- Unos **4 GB de RAM** disponibles para los contenedores.
- Una **API key de Gemini**, gratuita en [aistudio.google.com/apikey](https://aistudio.google.com/apikey).

### Pasos

**1. Clonar el repositorio**

```bash
git clone https://github.com/ValentinaCastrillonGomez/triage.git
cd triage
```

**2. Crear el archivo `.env`** a partir de la plantilla:

```bash
cp .env.example .env        # en Windows (cmd): copy .env.example .env
```

Abrir `.env` y completar `GEMINI_API_KEY`. El resto ya trae valores de desarrollo.

**3. Levantar todo con un solo comando**

```bash
docker compose up --build
```

Levanta PostgreSQL, Kafka, Redis, `ms-triage` y `ms-asistente`. La primera vez tarda varios minutos.

**4. Verificar que los servicios estén listos**

```bash
curl http://localhost:8081/actuator/health/readiness   # ms-triage
curl http://localhost:8082/actuator/health/readiness   # ms-asistente
```

Ambos deben responder `{"status":"UP"}`.

**5. Hacer una primera petición**

```bash
# Registrar un paciente (debe clasificar como CRITICO)
curl -X POST http://localhost:8081/triage/pacientes \
  -H "X-API-Key: dev-enfermeria" -H "Content-Type: application/json" \
  -d '{"nombreCompleto":"Paciente E1","edad":45,"frecuenciaCardiaca":130,"presionSistolica":180,"presionDiastolica":110,"spo2":97,"temperatura":36.8,"dolor":8,"gcs":15,"quejaPrincipal":"Dolor toracico"}'

# Consultar al asistente (debe responder citando PROTO-001)
curl -X POST http://localhost:8082/asistente/consulta \
  -H "X-API-Key: dev-medico" -H "Content-Type: application/json" \
  -d '{"pregunta":"Cuales son las medidas iniciales ante una crisis hipertensiva?"}'
```

**Detener el entorno:** `docker compose down`. Para borrar también los datos: `docker compose down -v`.

### Servicios y puertos

| Servicio | URL |
| :--- | :--- |
| ms-triage | http://localhost:8081 |
| ms-asistente | http://localhost:8082 |
| Alertas en vivo (SSE) | `curl -N -H "X-API-Key: dev-medico" http://localhost:8082/alertas/stream` |
| Jaeger (opcional, perfil `observabilidad`) | http://localhost:16686 |
| Kafka UI (opcional, perfil `tools`) | http://localhost:8090 |

Los perfiles opcionales se activan con `docker compose --profile observabilidad --profile tools up -d`.

### Configuración

Todas las variables están documentadas en [`.env.example`](.env.example). Las más útiles:

| Variable | Para qué sirve | Valor por defecto |
| :--- | :--- | :--- |
| `GEMINI_API_KEY` | API key del proveedor de IA | (vacía, obligatoria para el asistente) |
| `TRIAGE_SLA_INTERVALO` | Cada cuánto se evalúan los SLA | `30s` |
| `TRIAGE_SLA_FACTOR` | Multiplica el tiempo de vencimiento (`0.1` para demos) | `1.0` |
| `TRIAGE_API_KEYS`, `ASISTENTE_API_KEYS` | Claves de acceso con formato `clave:ROL` | claves `dev-*` |
| `ALERTAS_WEBHOOK_URL` | Webhook de Teams, Slack o Discord para las alertas | (vacío, deshabilitado) |
| `OTEL_EXPORT_ENABLED` | Exporta trazas a Jaeger | `false` |

**Probar el escalamiento sin esperar:** en `.env`, `TRIAGE_SLA_INTERVALO=10s` y `TRIAGE_SLA_FACTOR=0.1`, y reiniciar con `docker compose up -d`. El factor acorta el vencimiento sin cambiar el SLA informado: un paciente CRITICO (SLA 5 min) se escala a los ~30-40 s. Se puede ver en `GET /triage/pacientes/{id}` (`flags.escalado`) y en `/actuator/prometheus` (`triage_escalamientos_total`).

**Modelos de IA** (configurables): chat `gemini-3.5-flash-lite`, embeddings `gemini-embedding-001`, umbral de similitud 0,70 (calibración en el [ADR-0002](docs/adr/0002-asistente-ia-rag-y-modo-degradado.md)).

### Probar la API con Postman

Todos los endpoints requieren el header `X-API-Key`. La colección [`docs/postman/VidaCruz.postman_collection.json`](docs/postman/VidaCruz.postman_collection.json) recorre E1-E6, las transiciones, la auditoría, el reporte, las 3 consultas del asistente y la seguridad, con asserts automáticos. Se puede importar en Postman o correr desde la terminal con Node.js:

```bash
npx newman run docs/postman/VidaCruz.postman_collection.json \
  --folder "1. Salud (público)" --folder "2. RF-01 Registro y clasificación (E1-E6)" \
  --folder "3. RF-02 Flujo de estados" --folder "4. RF-05 Reporte de operación (ADMIN)" \
  --folder "5. RF-04 Asistente clínico" --folder "6. Seguridad"
```

La carpeta 7 abre el stream de alertas (SSE), que queda abierto: se prueba a mano desde Postman.

### Observabilidad

- **Probes:** `/actuator/health/liveness` y `/actuator/health/readiness` (públicas). La readiness incluye la BD (triage) y Redis + corpus indexado (asistente).
- **Logs:** JSON (formato ECS) con `traceId`/`spanId` para correlación. El mismo `traceId` aparece en los logs de ambos servicios para una misma operación (por ejemplo, el registro en triaje y su procesamiento en el asistente).
- **Métricas:** `/actuator/prometheus` (rol ADMIN): `triage_clasificaciones_total{nivel}`, `triage_escalamientos_total{nivel}`, `asistente_llm_latencia_seconds{operacion}`, `asistente_consultas_total{resultado}`, entre otras.
- **Trazado distribuido (OpenTelemetry):** la traza de una petición al triaje continúa en el asistente a través de Kafka. El outbox guarda el `traceparent` y el consumidor lo retoma con la observación de reactor-kafka. Para verla en Jaeger:

```bash
# en .env: OTEL_EXPORT_ENABLED=true
docker compose --profile observabilidad up -d   # UI en http://localhost:16686
```

## 4. Despliegue en Azure

Azure Container Apps en **Central US** ([ADR-0003](docs/adr/0003-alertas-seguridad-y-despliegue.md)):

| Servicio | URL pública |
| :--- | :--- |
| ms-triage | https://ms-triage.graybay-62eac09d.centralus.azurecontainerapps.io |
| ms-asistente | https://ms-asistente.graybay-62eac09d.centralus.azurecontainerapps.io |

- `GET /actuator/health/readiness` es público. El resto exige `X-API-Key`; las claves de Azure no están en el repositorio.
- Para usar la colección de Postman contra Azure, cambiar `baseTriage`, `baseAsistente` y las tres `apiKey*`.
- El entorno puede estar apagado para reducir costos.

Componentes: environment con VNet propia, PostgreSQL Flexible B1ms con TLS, Kafka (KRaft) y Redis como Container Apps con ingress TCP interno, imágenes en ACR descargadas con identidad administrada y logs en Log Analytics.

**Desplegar en una suscripción propia.** Requiere [Azure CLI](https://learn.microsoft.com/cli/azure/install-azure-cli) con sesión iniciada (`az login`), [PowerShell 7](https://learn.microsoft.com/powershell/scripting/install/installing-powershell) (`pwsh`, disponible en Windows, macOS y Linux), Docker o Podman, y `GEMINI_API_KEY` en `.env`:

```bash
pwsh deploy/azure/desplegar.ps1 -Contenedores docker   # crea o actualiza todo
pwsh deploy/azure/apagar.ps1                           # desactiva las apps y detiene PostgreSQL
pwsh deploy/azure/apagar.ps1 -Encender                 # vuelve a encender
az group delete -n rg-vidacruz --yes                   # borra todos los recursos
```

- **Kubernetes:** `deploy/k8s/` tiene los manifests con Kustomize (Deployments con probes, recursos y `securityContext`, Services, ConfigMap, plantilla de Secret e infraestructura de desarrollo). Se aplican con `kubectl apply -k deploy/k8s`.
- **CI/CD** (`.github/workflows/ci-cd.yml`): en cada push o PR corre los tests de ambos servicios. En `main` además:
  - construye las imágenes y las etiqueta con el SHA del commit;
  - las sube al ACR;
  - actualiza las Container Apps;
  - hace un smoke test contra las URLs públicas.

  Se autentica en Azure por OIDC, sin secretos en GitHub, con una identidad limitada al resource group. Los cambios que solo tocan documentación no disparan el pipeline.

---

## 5. Tests

Requieren **JDK 21** y **Docker en ejecución** (Testcontainers).

```bash
cd ms-triage && ./gradlew build        # en Windows: gradlew.bat build
cd ../ms-asistente && ./gradlew build  # con GEMINI_API_KEY definida corre además la evaluación contra Gemini real
```

- **ms-triage:** unitarios de dominio y casos de uso; integración con PostgreSQL y Kafka (Testcontainers).
- **ms-asistente:** unitarios del RAG y del guardrail de citas; integración con Kafka y Redis. El LLM se reemplaza por modelos falsos (`ModelosFalsos`).
- **Ambos:** tests de seguridad, de arquitectura (ArchUnit) y BlockHound para detectar llamadas bloqueantes.
