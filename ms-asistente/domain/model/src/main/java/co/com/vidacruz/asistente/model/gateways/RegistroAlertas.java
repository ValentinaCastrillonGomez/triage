package co.com.vidacruz.asistente.model.gateways;

import co.com.vidacruz.asistente.model.alerta.AlertaEscalamiento;
import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;

import java.util.UUID;

/** Deduplicación e historial reciente de alertas. */
public interface RegistroAlertas {

    Mono<Boolean> yaNotificada(UUID eventId);

    /** Marca la alerta como notificada y la agrega al historial reciente. */
    Mono<Void> registrar(AlertaEscalamiento alerta);

    /**
     * Alertas recientes, en orden cronológico, posteriores a {@code ultimoEventId}.
     * Si el id es null o ya no está en el historial, devuelve todo el historial reciente.
     */
    Flux<AlertaEscalamiento> recientesDesde(UUID ultimoEventId);
}
