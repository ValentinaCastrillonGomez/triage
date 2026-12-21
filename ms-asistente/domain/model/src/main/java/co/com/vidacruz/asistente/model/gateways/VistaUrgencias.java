package co.com.vidacruz.asistente.model.gateways;

import co.com.vidacruz.asistente.model.urgencias.NivelTriaje;
import reactor.core.publisher.Mono;

import java.time.Instant;
import java.util.Map;
import java.util.UUID;

/**
 * Vista materializada de pacientes activos. Todas las operaciones son idempotentes,
 * porque los eventos pueden llegar duplicados (entrega at-least-once).
 */
public interface VistaUrgencias {

    /** Marca al paciente como activo, salvo que ya haya sido dado de alta. */
    Mono<Void> marcarActivo(UUID pacienteId, NivelTriaje nivel);

    /** Retira al paciente de los activos y recuerda que fue dado de alta. */
    Mono<Void> marcarAlta(UUID pacienteId);

    Mono<Void> registrarActualizacion(Instant momento);

    Mono<Map<NivelTriaje, Long>> contarActivos();

    Mono<Instant> ultimaActualizacion();
}
