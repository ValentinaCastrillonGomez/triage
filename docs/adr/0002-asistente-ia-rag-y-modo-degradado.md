# ADR-0002: Asistente clínico con IA: RAG, anti-alucinación y modo degradado

- **Estado:** Aceptado · **Fecha:** 2026-12-20

Agrupa las decisiones del servicio de Asistente sobre el uso del LLM: el pipeline RAG con su vector store y guardrails (RN-05), y la resiliencia ante la falla del proveedor.

## 1. RAG con Spring AI, vector store en memoria y guardrails anti-alucinación

### Contexto

El asistente responde preguntas clínicas solo con base en el corpus oficial y cita las fuentes (RN-05). Si no hay protocolo relevante, debe decirlo sin generar contenido clínico. El corpus es pequeño (3 protocolos obligatorios más algunos propios, unos 20 chunks). Se busca costo cero (capa gratuita).

### Decisión

**Framework y proveedor.** Spring AI 1.x con el starter `openai` apuntando al endpoint compatible con OpenAI de **Google Gemini** (free tier), tanto para chat como para embeddings. El proveedor se cambia por configuración (`base-url`, modelo, `GEMINI_API_KEY` en una variable de entorno). Tras los puertos de dominio `ModeloLenguaje` y `RepositorioProtocolos` se puede usar OpenAI, GitHub Models o Azure OpenAI sin tocar los casos de uso.

**Vector store:** `SimpleVectorStore` en memoria.

- Con unos 20 chunks, la búsqueda exacta (fuerza bruta) es instantánea y no hace falta ANN.
- No agrega infraestructura en Azure (pgvector obligaría a darle una BD al asistente y a habilitar la extensión).
- Se indexa al arranque desde `classpath:corpus/*.md` (en `ms-asistente/applications/app-service/src/main/resources/corpus/`, así viaja dentro de la imagen), separando por sección con metadatos `protocolo` y `seccion`. El readiness queda en `DOWN` hasta que el índice está listo, para que no entre tráfico sin índice.

**Pipeline con guardrails en capas:**

1. **Umbral de similitud (pre-LLM):** si ningún chunk supera el umbral, se devuelve directamente el aviso fijo, sin llamar al LLM. Así se elimina el riesgo de alucinar en el caso de "diabetes tipo 2", y además se ahorra cuota.
2. **Prompt restrictivo:** el sistema solo puede usar el contexto entregado, debe responder en JSON (`respuesta`, `fuentes[]` con etiquetas F1…Fn, `sinCoincidencia`) y tiene prohibido usar conocimiento propio. Temperatura 0.
3. **Validación posterior (post-LLM):** cada fuente citada debe pertenecer al conjunto de chunks **recuperados**, no solo al corpus. Si queda cero fuentes válidas, `sinCoincidencia = true` o el JSON no es válido, se responde con el aviso fijo. Las `fuentes` de la respuesta se construyen con los metadatos de los chunks, nunca con texto del LLM.
4. El umbral y el top-k son configurables (`RAG_UMBRAL_SIMILITUD`, `asistente.rag.max-fragmentos`).

**Modelos:** chat `gemini-3.5-flash-lite` (~1 s por respuesta; `gemini-3.5-flash` tardaba ~19 s, incompatible con un timeout clínico razonable) y embeddings `gemini-embedding-001` (3072 dimensiones). Ambos se cambian por variable de entorno (`LLM_CHAT_MODEL`, `LLM_EMBEDDING_MODEL`).

**Calibración del umbral (2026-12-21, con Gemini real).** Similitud del mejor fragmento recuperado:

| Pregunta | Mejor similitud |
| :--- | :--- |
| Medidas iniciales en crisis hipertensiva (PROTO-001) | 0,834 |
| Primer antibiótico en sepsis (PROTO-002) | 0,807 |
| Dosis de adrenalina en anafilaxia (PROTO-004) | 0,780 |
| Rehidratación en deshidratación severa (PROTO-003) | 0,811 |
| Criterios qSOFA (PROTO-002) | 0,789 |
| *Tratamiento de diabetes tipo 2 (sin protocolo)* | *0,573* |
| *Inmovilización de fractura de cadera* | *0,562* |
| *Dosis de paracetamol* | *0,608* |
| *Infarto agudo de miocardio* | *0,672* |
| *Migraña* | *0,591* |

Se fijó **0,70**: deja un margen de 0,08 sobre el positivo más bajo y de 0,03 bajo el negativo más alto (infarto, cercano semánticamente a hipertensión). Si un negativo llegara a superar el umbral, el modelo (regla 2 del prompt) y el guardrail de citas son la segunda y tercera barrera. `EvaluacionRagGeminiIT` verifica las consultas de referencia contra el modelo real cuando hay `GEMINI_API_KEY`.

**Política estricta de citas:** si el modelo cita *una sola* etiqueta que no se le entregó, se descarta toda la respuesta (RN-05: "si la fuente no existe en el corpus, la respuesta es inválida").

### Consecuencias

**A favor**

- Cumplimiento verificable de RN-05: una respuesta no puede salir sin una fuente válida.
- Costo cero e infraestructura mínima.

**En contra**

- Se re-embeben unos 20 chunks en cada arranque (trivial para la cuota). Si el LLM no está disponible al arrancar, el pod no queda listo hasta que pueda indexar.
- No escala a corpus grandes. El puerto `RepositorioProtocolos` permite migrar a pgvector o Azure AI Search.

### Alternativas descartadas

- **pgvector:** buena opción a escala, pero excesiva para este corpus y agrega dependencia de BD al asistente.
- **Redis Stack (vector):** el Redis de Azure Container Apps sería la imagen estándar, y Azure Cache no tiene tier gratuito.
- **LangChain4j:** también es válido. Se prefirió Spring AI por su integración nativa con Spring Boot (autoconfiguración, observabilidad Micrometer de las llamadas al LLM).

## 2. Circuit breaker y modo degradado (`503`) sobre el proveedor de LLM

### Contexto

El proveedor de IA (Gemini free tier) puede fallar, tardar o limitar la tasa (`429`). Ante esa falla el asistente debe responder `503` con un mensaje claro, y el triaje nunca debe verse afectado. Además, los clientes de Spring AI hacen I/O bloqueante, lo que no puede ocurrir en el event loop de Netty.

### Decisión

- Todo acceso al LLM (chat **y** embeddings de la pregunta) pasa por `ResilienciaLlm`, usado por los adaptadores `ModeloLenguajeChat` e `IndiceProtocolos` (puertos `ModeloLenguaje` y `RepositorioProtocolos`).
- Aislamiento del event loop: `Mono.fromCallable(() -> chatClient.call(...)).subscribeOn(Schedulers.boundedElastic())`. BlockHound se activa en los tests para detectar bloqueos.
- Resilience4j (operadores reactivos de `resilience4j-reactor`), en este orden:
  - `TimeLimiter`: 12 s (y timeout de lectura HTTP de 15 s).
  - `Retry`: 1 reintento (500 ms) solo para errores transitorios (`TransientAiException`, timeout, error de red).
  - `CircuitBreaker`: ventana de 10 llamadas (mínimo 4), se abre con 50% de fallos o 80% de llamadas lentas (más de 8 s), 30 s abierto, 2 llamadas en half-open.
- El `RetryTemplate` interno de Spring AI se desactiva (`spring.ai.retry.max-attempts=1`) para que los reintentos los gobierne solo Resilience4j.
- **Fallback explícito:** cualquier fallo, o el circuito abierto, se traduce en `AsistenteNoDisponibleException`, que el handler global convierte en `503` + `Retry-After: 30` + un `ProblemDetail` con el mensaje "Asistente en modo degradado…".
- El aviso de "no existe protocolo" (sin coincidencia por similitud) **no** depende del LLM una vez calculado el embedding de la pregunta. Si el embedding falla, se responde `503`: sin recuperación no se puede afirmar nada.
- `/asistente/estado-urgencias` y `/alertas/stream` no usan el LLM y siguen operando en modo degradado.
- El estado del circuito se expone como métrica de Resilience4j y no afecta el readiness. La latencia del LLM se mide en `asistente_llm_latencia_seconds{operacion,resultado}`.

### Consecuencias

**A favor**

- Falla rápida cuando el proveedor está caído, en lugar de agotar hilos.
- Comportamiento probado: `ConsultaRagIT` simula la caída del proveedor (ChatModel falso) y verifica el `503`, la apertura del circuito, que con el circuito abierto el modelo ya no se invoca, y que el resto del servicio sigue respondiendo.

**En contra**

- Respuestas `503` mientras el circuito está abierto aunque el proveedor ya se haya recuperado (hasta 30 s).

### Alternativas descartadas

- **Respuesta en caché o protocolos sin LLM como fallback:** devolver texto del corpus sin síntesis puede inducir a error; un `503` explícito es más seguro y el cliente puede reintentar.
