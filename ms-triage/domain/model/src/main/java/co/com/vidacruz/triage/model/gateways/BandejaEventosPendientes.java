package co.com.vidacruz.triage.model.gateways;

import co.com.vidacruz.triage.model.evento.EventoPendiente;
import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;

import java.util.UUID;

/** Lectura de la bandeja de salida por parte del relay. */
public interface BandejaEventosPendientes {

    /** Toma (y bloquea para otros relays) hasta {@code lote} eventos pendientes en orden de creación. */
    Flux<EventoPendiente> tomarPendientes(int lote);

    Mono<Void> marcarPublicado(UUID eventId);

    Mono<Void> registrarFallo(UUID eventId);
}
