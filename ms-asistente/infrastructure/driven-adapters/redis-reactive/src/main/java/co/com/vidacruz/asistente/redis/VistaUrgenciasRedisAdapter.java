package co.com.vidacruz.asistente.redis;

import co.com.vidacruz.asistente.model.gateways.VistaUrgencias;
import co.com.vidacruz.asistente.model.urgencias.NivelTriaje;
import lombok.RequiredArgsConstructor;
import org.springframework.data.redis.core.ReactiveStringRedisTemplate;
import org.springframework.stereotype.Repository;
import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;

import java.time.Duration;
import java.time.Instant;
import java.util.Map;
import java.util.UUID;

/**
 * Vista de urgencias en Redis con operaciones de conjunto, idempotentes por naturaleza:
 * <ul>
 *   <li>{@code urgencias:activos:{NIVEL}}: SET con los ids de pacientes activos (SADD / SREM / SCARD).</li>
 *   <li>{@code urgencias:alta:{id}}: marca de alta con TTL de 7 días, para que un evento atrasado o duplicado
 *       no vuelva a activar a un paciente ya dado de alta.</li>
 *   <li>{@code urgencias:actualizado}: instante del último evento procesado.</li>
 * </ul>
 */
@Repository
@RequiredArgsConstructor
public class VistaUrgenciasRedisAdapter implements VistaUrgencias {

    static final String PREFIJO_ACTIVOS = "urgencias:activos:";
    static final String PREFIJO_ALTA = "urgencias:alta:";
    static final String ACTUALIZADO = "urgencias:actualizado";
    static final Duration RETENCION_ALTA = Duration.ofDays(7);

    private final ReactiveStringRedisTemplate redis;

    @Override
    public Mono<Void> marcarActivo(UUID pacienteId, NivelTriaje nivel) {
        return redis.hasKey(PREFIJO_ALTA + pacienteId)
                .flatMap(dadoDeAlta -> dadoDeAlta
                        ? Mono.empty()
                        : redis.opsForSet().add(PREFIJO_ACTIVOS + nivel.name(), pacienteId.toString()))
                .then();
    }

    @Override
    public Mono<Void> marcarAlta(UUID pacienteId) {
        String id = pacienteId.toString();
        return redis.opsForValue().set(PREFIJO_ALTA + id, "1", RETENCION_ALTA)
                .thenMany(Flux.fromArray(NivelTriaje.values())
                        .concatMap(nivel -> redis.opsForSet().remove(PREFIJO_ACTIVOS + nivel.name(), id)))
                .then();
    }

    @Override
    public Mono<Void> registrarActualizacion(Instant momento) {
        return momento == null ? Mono.empty() : redis.opsForValue().set(ACTUALIZADO, momento.toString()).then();
    }

    @Override
    public Mono<Map<NivelTriaje, Long>> contarActivos() {
        return Flux.fromArray(NivelTriaje.values())
                .concatMap(nivel -> redis.opsForSet().size(PREFIJO_ACTIVOS + nivel.name())
                        .defaultIfEmpty(0L)
                        .map(n -> Map.entry(nivel, n)))
                .collectMap(Map.Entry::getKey, Map.Entry::getValue);
    }

    @Override
    public Mono<Instant> ultimaActualizacion() {
        return redis.opsForValue().get(ACTUALIZADO).map(Instant::parse);
    }
}
