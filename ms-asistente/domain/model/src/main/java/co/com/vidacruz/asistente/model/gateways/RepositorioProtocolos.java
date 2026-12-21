package co.com.vidacruz.asistente.model.gateways;

import co.com.vidacruz.asistente.model.protocolo.FragmentoRecuperado;
import reactor.core.publisher.Flux;

/** Búsqueda semántica sobre el corpus oficial de protocolos. */
public interface RepositorioProtocolos {

    /**
     * @return hasta {@code maximo} fragmentos con similitud >= {@code umbral}, de mayor a menor similitud.
     *         Falla con {@code AsistenteNoDisponibleException} si el proveedor de embeddings no está disponible.
     */
    Flux<FragmentoRecuperado> buscar(String pregunta, int maximo, double umbral);
}
