package co.com.vidacruz.asistente.usecase.alertas;

import co.com.vidacruz.asistente.model.alerta.AlertaEscalamiento;
import co.com.vidacruz.asistente.model.gateways.CanalAlertas;
import co.com.vidacruz.asistente.model.gateways.RegistroAlertas;
import lombok.RequiredArgsConstructor;
import reactor.core.publisher.Flux;

import java.util.UUID;

/**
 * Flujo de alertas para un cliente. Si el cliente se reconecta indicando la última alerta que recibió
 * ({@code Last-Event-ID}), primero recibe las alertas recientes que se perdió y luego las nuevas.
 */
@RequiredArgsConstructor
public class SuscribirAlertasUseCase {

    private final RegistroAlertas registro;
    private final CanalAlertas canal;

    public Flux<AlertaEscalamiento> suscribir(UUID ultimoEventIdRecibido) {
        Flux<AlertaEscalamiento> perdidas = ultimoEventIdRecibido == null
                ? Flux.empty()
                : registro.recientesDesde(ultimoEventIdRecibido);
        return perdidas.concatWith(canal.suscribir());
    }
}
