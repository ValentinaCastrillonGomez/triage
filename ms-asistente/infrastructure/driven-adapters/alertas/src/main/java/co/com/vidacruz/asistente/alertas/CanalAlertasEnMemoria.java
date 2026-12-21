package co.com.vidacruz.asistente.alertas;

import co.com.vidacruz.asistente.model.alerta.AlertaEscalamiento;
import co.com.vidacruz.asistente.model.gateways.CanalAlertas;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;
import reactor.core.publisher.Flux;
import reactor.core.publisher.Sinks;

/**
 * Difusión en memoria hacia los clientes SSE conectados a esta réplica.
 * {@code directBestEffort}: un cliente lento no frena a los demás; cada suscriptor tiene su propio buffer
 * acotado y, si lo desborda, se descartan sus alertas más viejas (el historial permite recuperarlas).
 */
@Slf4j
@Component
public class CanalAlertasEnMemoria implements CanalAlertas {

    static final int BUFFER_POR_CLIENTE = 256;

    private final Sinks.Many<AlertaEscalamiento> sink = Sinks.many().multicast().directBestEffort();

    @Override
    public void publicar(AlertaEscalamiento alerta) {
        Sinks.EmitResult resultado = sink.tryEmitNext(alerta);
        if (resultado.isFailure() && resultado != Sinks.EmitResult.FAIL_ZERO_SUBSCRIBER) {
            log.warn("No se pudo difundir la alerta {}: {}", alerta.eventId(), resultado);
        }
    }

    @Override
    public Flux<AlertaEscalamiento> suscribir() {
        return sink.asFlux().onBackpressureBuffer(BUFFER_POR_CLIENTE, descartada ->
                log.warn("Cliente SSE lento: se descarta la alerta {}", descartada.eventId()));
    }
}
