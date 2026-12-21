package co.com.vidacruz.asistente.usecase.urgencias;

import co.com.vidacruz.asistente.model.evento.EventoTriaje;
import co.com.vidacruz.asistente.model.gateways.VistaUrgencias;
import lombok.RequiredArgsConstructor;
import reactor.core.publisher.Mono;

/**
 * RF-04 B: proyecta los eventos de triaje en la vista de pacientes activos.
 * Cualquier evento distinto del alta confirma al paciente como activo; el alta lo retira.
 * Las operaciones son idempotentes, así que los duplicados no alteran los conteos.
 */
@RequiredArgsConstructor
public class ActualizarVistaUrgenciasUseCase {

    private final VistaUrgencias vista;

    public Mono<Void> procesar(EventoTriaje evento) {
        Mono<Void> cambio = switch (evento.tipo()) {
            case PACIENTE_REGISTRADO, PACIENTE_EN_CONSULTA, PACIENTE_ESCALADO ->
                    vista.marcarActivo(evento.pacienteId(), evento.nivel());
            case PACIENTE_ALTA -> vista.marcarAlta(evento.pacienteId());
        };
        return cambio.then(Mono.defer(() -> vista.registrarActualizacion(evento.occurredAt())));
    }
}
