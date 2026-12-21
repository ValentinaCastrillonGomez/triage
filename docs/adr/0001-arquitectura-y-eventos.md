# ADR-0001: Arquitectura, integración por eventos y consistencia

- **Estado:** Aceptado · **Fecha:** 2026-12-20

Agrupa las decisiones de estructura del sistema: cómo se descompone, cómo se comunican los servicios y cómo se garantiza la consistencia entre estado, auditoría y eventos.

## 1. Dos microservicios con arquitectura hexagonal reactiva

### Contexto

El sistema necesita al menos dos microservicios reactivos (Triage y Asistente Clínico), sin bloqueos en el event loop y con un despliegue de bajo costo en Azure.

### Decisión

1. **Dos servicios**, alineados con dos *bounded contexts* distintos:
   - `ms-triage`: dueño del ciclo de vida clínico del paciente y de su auditoría. Es la fuente de verdad (PostgreSQL).
   - `ms-asistente`: el contexto de apoyo a la decisión médica: RAG sobre protocolos, la vista operativa (proyección CQRS de los eventos) y las alertas al equipo médico (RF-06).
2. **No se crea un tercer servicio** de notificaciones: las alertas son otro consumidor del mismo stream, que ya vive en el servicio orientado al médico. Separarlo agrega un despliegue más (costo y operación) sin un beneficio claro a este volumen. Se puede extraer después sin tocar triaje, porque solo depende del topic.
3. **Comunicación solo asíncrona** de triage hacia asistente vía Kafka. Triage no conoce al asistente, así que su disponibilidad no depende de él.
4. **Arquitectura hexagonal (Clean Architecture, scaffold de Bancolombia)** en cada servicio, en su variante reactiva: los puertos devuelven `Mono`/`Flux`, el dominio es Java puro y las reglas (RN-01, RN-02, transiciones) son funciones puras testeables sin Spring. ArchUnit hace cumplir las dependencias.

### Consecuencias

**A favor**

- Aislamiento de fallas: si el LLM o el asistente caen, el triaje no se entera.
- La vista de urgencias escala y se reconstruye sola desde el log de Kafka.

**En contra**

- Consistencia eventual entre triaje y la vista del asistente (segundos).
- Más piezas de infraestructura (Kafka, Redis) que un monolito modular.

### Alternativas descartadas

- **Monolito modular:** no cumple el mínimo de dos servicios.
- **Servicio separado de notificaciones o de reportes:** el costo operativo y de Azure no se justifica a este volumen. Los reportes necesitan los datos de triaje en SQL, así que se quedan allí.

## 2. Eventos JSON con sobre estilo CloudEvents y clave `pacienteId`

### Contexto

Los eventos `paciente_registrado`, `paciente_en_consulta`, `paciente_alta` y `paciente_escalado` viajan por un único topic `triaje.eventos`, con formato libre. El consumidor necesita reconstruir el estado de la urgencia sin consultar a triaje, de forma idempotente y en orden por paciente.

### Decisión

- **JSON** con un sobre común (`eventId`, `eventType`, `eventVersion`, `occurredAt`, `source`, `pacienteId`, `data`) inspirado en CloudEvents. El contrato completo está en la sección [Contrato de eventos](#contrato-de-eventos).
- **Clave del mensaje = `pacienteId`:** todos los eventos de un paciente caen en la misma partición, así que el orden por paciente está garantizado.
- **Un solo topic** con discriminador `eventType`: preserva el orden entre tipos de evento del mismo paciente.
- Eventos **autosuficientes** (llevan `nivel`) y consumidores **idempotentes** (`eventId`).
- `traceparent` en los headers para el trazado distribuido.

### Consecuencias

**A favor**

- Legible y depurable (Kafka UI, logs), sin infraestructura adicional.
- Contratos explícitos y versionados con `eventVersion`.

**En contra**

- Sin validación de esquema en el broker. Se mitiga con DTOs tipados compartidos solo como contrato documentado, tests de contrato en cada lado y una DLQ para los mensajes inválidos.

### Alternativas descartadas

- **Avro + Schema Registry:** da validación fuerte, pero agrega un componente más que desplegar y pagar en Azure, y es excesivo para 4 eventos.
- **Un topic por evento:** se pierde el orden relativo entre eventos de un mismo paciente.

### Contrato de eventos

- **Topic:** `triaje.eventos` · 3 particiones · retención 7 días · DLQ: `triaje.eventos.dlq`
- **Clave:** `pacienteId` (garantiza el orden de los eventos de un mismo paciente)
- **Valor:** JSON UTF-8
- **Headers:** `eventType`, `traceparent` (W3C)

#### Sobre (envelope)

```json
{
  "eventId": "b3a0e3c4-…",
  "eventType": "paciente_registrado",
  "eventVersion": 1,
  "occurredAt": "2026-12-20T14:03:11.402Z",
  "source": "ms-triage",
  "pacienteId": "6f1c…",
  "data": { }
}
```

#### Eventos

| eventType | Se emite cuando | `data` |
| :--- | :--- | :--- |
| `paciente_registrado` | RF-01, alta del registro | `nivel`, `slaMinutos`, `estado: REGISTRADO`, `fechaRegistro` |
| `paciente_en_consulta` | RF-02, REGISTRADO → EN_CONSULTA | `nivel`, `estadoAnterior`, `estado`, `escalado` |
| `paciente_alta` | RF-02, → ALTA | `nivel`, `estadoAnterior`, `estado`, `escalado` |
| `paciente_escalado` | RF-03, SLA superado | `nivel`, `slaMinutos`, `fechaRegistro`, `fechaEscalamiento`, `minutosEsperando` |

Todos los eventos llevan `nivel`, para que los consumidores sean autosuficientes (no necesitan consultar triaje).

#### Garantías

- **Productor:** transactional outbox, entrega *at-least-once*; productor Kafka con `enable.idempotence=true` y `acks=all`.
- **Consumidores:** deben ser idempotentes. El asistente usa operaciones de conjunto en Redis (SADD/SREM), recuerda las altas 7 días y deduplica alertas por `eventId` (clave Redis con TTL de 24 h). Consume con reactor-kafka en dos consumer groups (`asistente-vista-urgencias`, `asistente-alertas`), con commit manual después de procesar; los mensajes mal formados van a la DLQ.
- **Evolución:** cambios compatibles hacia atrás (agregar campos) sin subir `eventVersion`; los cambios incompatibles suben la versión.

## 3. Transactional outbox y escalamiento idempotente con UPDATE condicional

### Contexto

Cada cambio clínico debe 1) persistirse, 2) auditarse (RN-04) y 3) publicarse en Kafka. Escribir en la BD y publicar en Kafka por separado (*dual write*) puede dejar un estado inconsistente: un evento sin auditoría o un cambio sin evento. Además, el escalamiento debe ocurrir una única vez (RN-03), incluso con varias réplicas del servicio corriendo el scheduler.

### Decisión

**Outbox.** En una misma transacción R2DBC (`TransactionalOperator`) se escriben el cambio en `pacientes`, la fila en `auditoria_clinica` y el evento en `outbox_eventos`. Un *relay* reactivo (`Flux.interval`) toma lotes pendientes con `SELECT … FOR UPDATE SKIP LOCKED`, los publica con el productor Kafka (callback asíncrono envuelto en `Mono`, sin bloquear) y los marca como publicados.

**Escalamiento idempotente.** El scheduler no hace un "leer y luego escribir". Ejecuta un único UPDATE atómico:

```sql
UPDATE pacientes
   SET escalado = true, fecha_escalamiento = now()
 WHERE estado = 'REGISTRADO'
   AND escalado = false
   AND fecha_registro + make_interval(mins => sla_minutos) < now()
RETURNING *;
```

Solo las filas que efectivamente cambiaron generan auditoría y outbox, dentro de la misma transacción. Un segundo intento no encuentra filas, así que no hay evento duplicado. Los pacientes EN_CONSULTA o en ALTA quedan excluidos por el `WHERE`. Además, hay un índice parcial sobre `(fecha_registro) WHERE estado = 'REGISTRADO' AND escalado = false`.

**Auditoría inmutable.** La API no expone borrado y un trigger de PostgreSQL rechaza `UPDATE` y `DELETE` sobre `auditoria_clinica`.

### Consecuencias

**A favor**

- Atomicidad entre estado, auditoría y evento, y entrega *at-least-once* garantizada aunque Kafka esté caído (el triaje sigue funcionando).
- Seguro con N réplicas sin locks distribuidos.

**En contra**

- Latencia de publicación igual al intervalo del relay (~500 ms) y posibles duplicados ante una caída entre la publicación y la marca. Se resuelve con consumidores idempotentes (sección 2).
- La tabla outbox crece. Para producción se agregaría una purga periódica de los eventos publicados con más de 7 días; no se implementó por el volumen de la prueba.

### Alternativas descartadas

- **Publicar directo después del commit:** se pierden eventos si Kafka falla o el pod muere.
- **Debezium / CDC:** es robusto, pero agrega Kafka Connect, que hay que desplegar y pagar.
- **ShedLock o un lock distribuido para el scheduler:** el UPDATE condicional ya resuelve la concurrencia.
