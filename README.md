# VidaCruz — Sistema de Triaje Digital con Asistente Clínico

Backend reactivo (Spring Boot 3 + WebFlux + Project Reactor) compuesto por dos microservicios que se integran de forma asíncrona por Kafka:

| Servicio | Responsabilidad | Persistencia |
| :--- | :--- | :--- |
| **ms-triage** | Registro y clasificación automática (RN-01), flujo de estados (RF-02), monitoreo de SLA y escalamiento (RF-03), reporte de operación con SQL avanzado (RF-05), auditoría clínica (RN-04). Publica eventos en `triaje.eventos`. | PostgreSQL (R2DBC) |
| **ms-asistente** | Consulta de protocolos con RAG y anti-alucinación (RF-04 A), vista del estado de la urgencia reconstruida desde Kafka (RF-04 B), alertas de escalamiento al equipo médico (RF-06). | Redis (vista materializada) + vector store en memoria |


**Accesos rápidos:**
- [Arquitectura](#1-arquitectura)
- [Ejecución local](#3-ejecución-local)
- [Azure](#4-despliegue-en-azure)
- [Tests](#5-tests)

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

Las decisiones principales están en los ADR:

| ADR | Decisión |
| :--- | :--- |
| [0001](docs/adr/0001-descomposicion-y-arquitectura.md) | Dos microservicios con arquitectura hexagonal reactiva |
| [0002](docs/adr/0002-formato-eventos-kafka.md) | Eventos JSON con sobre (estilo CloudEvents) y clave `pacienteId` |
| [0003](docs/adr/0003-outbox-e-idempotencia-escalamiento.md) | Transactional outbox y escalamiento idempotente con UPDATE condicional |
| [0004](docs/adr/0004-rag-vector-store-y-anti-alucinacion.md) | RAG con Spring AI, vector store en memoria y guardrails anti-alucinación |
| [0005](docs/adr/0005-modo-degradado-llm.md) | Circuit breaker y modo degradado (`503`) sobre el LLM |
| [0006](docs/adr/0006-alertas-escalamiento.md) | RF-06: alertas por SSE y webhook configurable |
| [0007](docs/adr/0007-autenticacion-api-key.md) | Autenticación por API key |
| [0008](docs/adr/0008-despliegue-azure-container-apps.md) | Despliegue en Azure Container Apps (optimizado para la capa gratuita) |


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

**Prerrequisitos:** Podman 5+ (o Docker) con un proveedor de Compose v2, y una API key de Gemini ([aistudio.google.com](https://aistudio.google.com/apikey)). El JDK solo hace falta para desarrollar, porque la compilación ocurre dentro del contenedor. El stack completo usa cerca de 3 GB de RAM. Con Podman sobre WSL, la memoria la define WSL (por defecto, el 50% de la RAM del equipo) y se ajusta en `%UserProfile%\.wslconfig`.

Levantar todo con un solo comando (el archivo es Compose estándar, así que también funciona `docker compose up --build`):

```powershell
Copy-Item .env.example .env   # completar GEMINI_API_KEY y las API keys de los servicios
podman compose up --build     # PostgreSQL, Kafka, Redis, ms-triage, ms-asistente
```

| Servicio | URL |
| :--- | :--- |
| ms-triage | http://localhost:8081 |
| ms-asistente | http://localhost:8082 (alertas en vivo: `curl -N -H "X-API-Key: dev-medico" http://localhost:8082/alertas/stream`) |
| Jaeger (perfil `observabilidad`) | http://localhost:16686 |
| Kafka UI (opcional, perfil `tools`) | http://localhost:8090 |

**Probar el escalamiento sin esperar:** en `.env`, `TRIAGE_SLA_INTERVALO=10s` y `TRIAGE_SLA_FACTOR=0.1`. El factor multiplica el tiempo de vencimiento sin cambiar el SLA informado: un CRITICO (SLA 5 min) se escala a los ~30-40 s. Se puede ver en `GET /triage/pacientes/{id}` (`flags.escalado`), en el topic (`paciente_escalado`) y en `/actuator/prometheus` (`triage_escalamientos_total`).

> En Windows PowerShell 5.1, `Invoke-RestMethod` muestra mal las tildes de las respuestas (las decodifica como Latin-1). El servicio responde UTF-8 válido: usa `curl.exe` o PowerShell 7.

**Modelos de IA** (configurables): chat `gemini-3.5-flash-lite`, embeddings `gemini-embedding-001`, umbral de similitud 0,70 (calibración en el [ADR-0004](docs/adr/0004-rag-vector-store-y-anti-alucinacion.md)).

### Probar la API

Los endpoints requieren `X-API-Key` (claves de desarrollo en `.env.example`: `dev-enfermeria`, `dev-medico`, `dev-admin`). La colección [`docs/postman/VidaCruz.postman_collection.json`](docs/postman/VidaCruz.postman_collection.json) recorre E1-E6, las transiciones, la auditoría, el reporte, las 3 consultas del asistente y la seguridad, con asserts automáticos:

```powershell
npx newman run docs/postman/VidaCruz.postman_collection.json --folder "2. RF-01 Registro y clasificación (E1-E6)"
```

### Observabilidad

- **Probes:** `/actuator/health/liveness` y `/actuator/health/readiness` (públicas). La readiness incluye la BD (triage) y Redis + corpus indexado (asistente).
- **Logs:** JSON (formato ECS) con `traceId`/`spanId` para correlación. El mismo `traceId` aparece en los logs de ambos servicios para una misma operación (por ejemplo, el registro en triaje y su procesamiento en el asistente).
- **Métricas:** `/actuator/prometheus` (rol ADMIN): `triage_clasificaciones_total{nivel}`, `triage_escalamientos_total{nivel}`, `asistente_llm_latencia_seconds{operacion}`, `asistente_consultas_total{resultado}`, entre otras.
- **Trazado distribuido (OpenTelemetry):** la traza de una petición al triaje continúa en el asistente a través de Kafka. El outbox guarda el `traceparent` y el consumidor lo retoma con la observación de reactor-kafka. Para verla en Jaeger:

```powershell
# en .env: OTEL_EXPORT_ENABLED=true
podman compose --profile observabilidad up -d   # UI en http://localhost:16686
```

## 4. Despliegue en Azure

Azure Container Apps en **Central US** ([ADR-0008](docs/adr/0008-despliegue-azure-container-apps.md)):

| Servicio | URL pública |
| :--- | :--- |
| ms-triage | https://ms-triage.graybay-62eac09d.centralus.azurecontainerapps.io |
| ms-asistente | https://ms-asistente.graybay-62eac09d.centralus.azurecontainerapps.io |

- `GET /actuator/health/readiness` es público. El resto exige `X-API-Key`; las claves de Azure se entregan aparte.
- El entorno puede estar apagado para ahorrar crédito; se enciende con `deploy/azure/apagar.ps1 -Encender`, que tarda unos 5 minutos. Conviene encenderlo antes de hacer push a `main`: el CD activa una revisión nueva de las apps, pero no arranca PostgreSQL.

Componentes: environment con VNet propia, PostgreSQL Flexible B1ms con TLS, Kafka (KRaft) y Redis como Container Apps con ingress TCP interno, imágenes en ACR descargadas con identidad administrada y logs en Log Analytics.

```powershell
./deploy/azure/desplegar.ps1            # crea o actualiza todo (requiere az login, podman y GEMINI_API_KEY en .env)
./deploy/azure/apagar.ps1               # desactiva las apps y detiene PostgreSQL
./deploy/azure/apagar.ps1 -Encender
az group delete -n rg-vidacruz --yes    # borrar todo al terminar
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

```bash
cd ms-triage && ./gradlew build      # requiere Docker o Podman para Testcontainers
cd ms-asistente && ./gradlew build   # con GEMINI_API_KEY definida corre además la evaluación contra Gemini real
```

| Servicio | Tests | Qué cubren |
| :--- | :---: | :--- |
| ms-triage | 154 | Unitarios: dominio y casos de uso. Integración: PostgreSQL y Kafka reales con Testcontainers. Seguridad y arquitectura. |
| ms-asistente | 69 (3 se omiten sin `GEMINI_API_KEY`) | Unitarios: guardrail, RAG y lector de eventos. Integración: Kafka y Redis reales, receptor de webhook y SSE. Seguridad y arquitectura. |


| Caso | Test |
| :--- | :--- |
| Clasificación E1 a E6 | `ClasificadorTriajeTest` y `PacientesApiIT` |
| Transiciones válidas e inválidas (`409`) | `EstadoClinicoTest`, `CambiarEstadoUseCaseTest` y `PacientesApiIT` |
| Idempotencia del escalamiento, incluso con dos evaluaciones concurrentes | `EscalarPacientesVencidosUseCaseTest` y `EscalamientoIT` |
| Citas del RAG y fuente inventada rechazada | `GuardrailCitasTest` y `ConsultaRagIT` |
| Sin coincidencia y sin alucinación | `ConsultarProtocolosUseCaseTest`, `ConsultaRagIT` y `EvaluacionRagGeminiIT` |
| Modo degradado (`503`) | `ConsultaRagIT` |

- **LLM:** en los tests se reemplaza por beans falsos de `ChatModel` y `EmbeddingModel` (`ModelosFalsos`), que permiten simular respuestas, citas inventadas, timeouts y caídas.
- **Llamadas bloqueantes:** BlockHound está activo en todos los tests y falla si algo bloquea el event loop. Así se detectaron la conexión perezosa de Lettuce (Redis) y la lectura de `/dev/urandom` en Linux.
- **CI:** GitHub Actions corre los dos `build` en cada push y publica cada test fallido como anotación.

---

