package co.com.vidacruz.triage.model.gateways;

import reactor.core.publisher.Mono;

/** Ejecuta una operación de forma atómica (todo o nada). */
public interface UnidadDeTrabajo {

    <T> Mono<T> enTransaccion(Mono<T> operacion);
}
