package co.com.vidacruz.triage.usecase.evento;

import co.com.vidacruz.triage.model.gateways.BandejaEventosPendientes;
import co.com.vidacruz.triage.model.gateways.PublicadorEventos;
import co.com.vidacruz.triage.model.gateways.UnidadDeTrabajo;
import lombok.RequiredArgsConstructor;
import reactor.core.publisher.Mono;

/**
 * Relay del transactional outbox. Publica en orden los eventos pendientes de un lote;
 * ante el primer fallo se detiene para no romper el orden por paciente y deja el resto para el siguiente ciclo.
 * Los ya publicados se marcan en la misma transacción que los bloqueó.
 */
@RequiredArgsConstructor
public class PublicarEventosPendientesUseCase {

    private final BandejaEventosPendientes bandeja;
    private final PublicadorEventos publicador;
    private final UnidadDeTrabajo unidadDeTrabajo;

    /** @return cantidad de eventos publicados en este ciclo */
    public Mono<Long> ejecutar(int lote) {
        return unidadDeTrabajo.enTransaccion(
                bandeja.tomarPendientes(lote)
                        .concatMap(evento -> publicador.publicar(evento)
                                .then(Mono.defer(() -> bandeja.marcarPublicado(evento.id())))
                                .thenReturn(true)
                                .onErrorResume(error -> bandeja.registrarFallo(evento.id()).thenReturn(false)))
                        .takeUntil(publicado -> !publicado)
                        .filter(Boolean::booleanValue)
                        .count());
    }
}
