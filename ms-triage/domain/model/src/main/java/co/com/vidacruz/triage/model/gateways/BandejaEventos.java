package co.com.vidacruz.triage.model.gateways;

import co.com.vidacruz.triage.model.evento.EventoTriaje;
import reactor.core.publisher.Mono;

/**
 * Bandeja de salida de eventos (transactional outbox). Encolar debe ocurrir dentro de la
 * misma transacción que el cambio de estado que origina el evento.
 */
public interface BandejaEventos {

    Mono<Void> encolar(EventoTriaje evento);
}
