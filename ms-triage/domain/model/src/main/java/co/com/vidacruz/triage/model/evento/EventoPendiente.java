package co.com.vidacruz.triage.model.evento;

import java.util.UUID;

/**
 * Evento ya serializado que espera ser publicado (transactional outbox).
 *
 * @param id          identificador del evento ({@code eventId})
 * @param pacienteId  clave de partición
 * @param tipo        código del evento ({@code eventType})
 * @param payload     sobre JSON listo para enviar
 * @param traceparent contexto de trazado W3C de la operación que lo originó (puede ser null)
 */
public record EventoPendiente(UUID id, UUID pacienteId, String tipo, String payload, String traceparent) {
}
