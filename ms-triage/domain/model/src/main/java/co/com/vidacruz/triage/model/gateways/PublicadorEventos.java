package co.com.vidacruz.triage.model.gateways;

import co.com.vidacruz.triage.model.evento.EventoPendiente;
import reactor.core.publisher.Mono;

/** Publica un evento en el bus de mensajería. Completa cuando el broker confirma la escritura. */
public interface PublicadorEventos {

    Mono<Void> publicar(EventoPendiente evento);
}
