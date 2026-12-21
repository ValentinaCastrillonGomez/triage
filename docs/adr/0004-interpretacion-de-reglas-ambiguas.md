# ADR-0004: Interpretación de reglas de negocio ambiguas

- **Estado:** Aceptado · **Fecha:** 2026-12-21

## Contexto

Varias reglas admiten más de una lectura y no hay a quién consultar. Cada interpretación cambia el comportamiento observable (nivel asignado, códigos HTTP, cifras del reporte), así que se fijan aquí y se cubren con tests.

## Decisión

### Clasificación (RN-01)

1. **Orden de evaluación:** niveles 1 → 2 → 3; gana el primero que se cumple, lo que garantiza que rija el de mayor gravedad. Ejemplo: E2 (FC 95, condición de nivel 3; SpO2 91, condición de nivel 2) queda en `URGENTE`.
2. **Nivel 5 solo desde nivel 4:** una queja administrativa no baja el nivel de un paciente con signos de nivel 1 a 3.
3. **Queja administrativa por coincidencia exacta:** la queja se normaliza (minúsculas, sin tildes, espacios colapsados) y debe ser **igual** a una frase de la lista. Que la contenga no basta: "Seguimiento de herida infectada" es una queja clínica, y clasificarla como nivel 5 retrasaría su atención hasta 120 minutos. Ante la duda, se prefiere el nivel de mayor prioridad. La lista es configurable.
4. La edad y la presión diastólica no intervienen en la clasificación; solo se validan.
5. Los umbrales se aplican tal cual, inclusivos o exclusivos. Los bordes (FC 40, 120 y 121; SpO2 89, 90, 93 y 94; temperatura 38.0 y 38.5) tienen tests.

### Estados y escalamiento (RF-02, RF-03)

6. `ESCALADO` es un **flag** (`escalado` + `fechaEscalamiento`), no un estado: el paciente sigue en `REGISTRADO` y conserva su nivel.
7. La transición a un mismo estado (`REGISTRADO` → `REGISTRADO`) es inválida: `409`.
8. El SLA se mide desde `fechaRegistro`; se escala cuando `now() > fechaRegistro + SLA` y el paciente sigue en `REGISTRADO`.
9. "Tiempo en el estado actual" se mide desde la última entrada de auditoría que cambió el estado.
10. En la auditoría, el escalamiento queda con `estadoAnterior = estadoNuevo = REGISTRADO` y el registro inicial con `estadoAnterior = null`.

### Reporte (RF-05)

11. Rango `[desde, hasta)`; sin zona horaria se asume UTC. Máximo 31 días; `desde >= hasta` responde `400`.
12. Agrupación por la hora de `fechaRegistro` en UTC. Las horas sin registros no se devuelven.
13. La espera promedio y el p95 solo consideran a los pacientes que entraron a consulta. Los que pasaron a `ALTA` directa o siguen esperando cuentan en los totales. El p95 usa `percentile_cont(0.95)`.

### Asistente (RF-04, RN-05)

14. "Pacientes activos" son los que no están en `ALTA`, incluidos los escalados. La vista es eventualmente consistente.
15. Sin protocolo relevante se responde `200` con un aviso fijo y `fuentes: []`: es una respuesta válida, no un error.
16. Si el modelo cita una sola fuente que no se le entregó, se descarta toda la respuesta y se devuelve el aviso.

### Generales

17. Los errores siguen RFC 7807 y los `400` incluyen `errores[{campo, mensaje}]`.
18. Los logs identifican al paciente solo por `pacienteId`, nunca por nombre.

## Consecuencias

**A favor**

- Comportamiento predecible y verificable en los casos límite.
- Las lecturas conservadoras (puntos 3 y 16) priorizan la seguridad del paciente.

**En contra**

- La coincidencia exacta exige que recepción registre la queja administrativa tal como está en la lista; una variante ("vacunación influenza") queda en nivel 4. El error es hacia mayor prioridad, que es el lado seguro.
