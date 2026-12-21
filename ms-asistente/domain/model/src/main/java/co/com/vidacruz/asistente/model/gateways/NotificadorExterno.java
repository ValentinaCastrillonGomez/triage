package co.com.vidacruz.asistente.model.gateways;

import co.com.vidacruz.asistente.model.alerta.AlertaEscalamiento;
import reactor.core.publisher.Mono;

/** Canal saliente hacia sistemas externos (Teams, Slack, Discord...). Puede estar deshabilitado. */
public interface NotificadorExterno {

    Mono<Void> notificar(AlertaEscalamiento alerta);
}
