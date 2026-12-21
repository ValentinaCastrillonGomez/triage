package co.com.vidacruz.asistente.usecase.urgencias;

import co.com.vidacruz.asistente.model.gateways.VistaUrgencias;
import co.com.vidacruz.asistente.model.urgencias.EstadoUrgencias;
import co.com.vidacruz.asistente.model.urgencias.NivelTriaje;
import lombok.RequiredArgsConstructor;
import reactor.core.publisher.Mono;

import java.time.Instant;
import java.util.EnumMap;
import java.util.Map;
import java.util.Optional;

@RequiredArgsConstructor
public class ConsultarEstadoUrgenciasUseCase {

    private final VistaUrgencias vista;

    public Mono<EstadoUrgencias> ejecutar() {
        return Mono.zip(vista.contarActivos(),
                        vista.ultimaActualizacion().map(Optional::of).defaultIfEmpty(Optional.empty()))
                .map(t -> {
                    Map<NivelTriaje, Long> conteos = new EnumMap<>(NivelTriaje.class);
                    for (NivelTriaje nivel : NivelTriaje.values()) {
                        conteos.put(nivel, t.getT1().getOrDefault(nivel, 0L));
                    }
                    long total = conteos.values().stream().mapToLong(Long::longValue).sum();
                    Instant actualizado = t.getT2().orElse(null);
                    return new EstadoUrgencias(conteos, total, actualizado);
                });
    }
}
