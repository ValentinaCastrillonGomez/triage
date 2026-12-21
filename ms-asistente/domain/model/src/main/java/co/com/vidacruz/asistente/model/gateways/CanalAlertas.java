package co.com.vidacruz.asistente.model.gateways;

import co.com.vidacruz.asistente.model.alerta.AlertaEscalamiento;
import reactor.core.publisher.Flux;

/** Canal en tiempo real hacia los clientes conectados (tableros de sala). */
public interface CanalAlertas {

    void publicar(AlertaEscalamiento alerta);

    Flux<AlertaEscalamiento> suscribir();
}
