package co.com.vidacruz.asistente.redis;

import co.com.vidacruz.asistente.model.alerta.AlertaEscalamiento;
import co.com.vidacruz.asistente.model.gateways.RegistroAlertas;
import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.data.redis.core.ReactiveStringRedisTemplate;
import org.springframework.stereotype.Repository;
import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;

import java.time.Duration;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.UUID;

/**
 * Deduplicación ({@code alertas:notificada:{eventId}}, TTL 24 h) e historial reciente
 * ({@code alertas:recientes}, lista acotada) de las alertas de escalamiento.
 */
@Repository
public class RegistroAlertasRedisAdapter implements RegistroAlertas {

    static final String PREFIJO_NOTIFICADA = "alertas:notificada:";
    static final String RECIENTES = "alertas:recientes";
    static final Duration RETENCION_DEDUPE = Duration.ofHours(24);

    private final ReactiveStringRedisTemplate redis;
    private final ObjectMapper objectMapper;
    private final int tamanoHistorial;

    public RegistroAlertasRedisAdapter(ReactiveStringRedisTemplate redis, ObjectMapper objectMapper,
                                       @Value("${asistente.alertas.historial:50}") int tamanoHistorial) {
        this.redis = redis;
        this.objectMapper = objectMapper;
        this.tamanoHistorial = tamanoHistorial;
    }

    @Override
    public Mono<Boolean> yaNotificada(UUID eventId) {
        return redis.hasKey(PREFIJO_NOTIFICADA + eventId);
    }

    @Override
    public Mono<Void> registrar(AlertaEscalamiento alerta) {
        return Mono.fromCallable(() -> objectMapper.writeValueAsString(alerta))
                .flatMap(json -> redis.opsForValue().set(PREFIJO_NOTIFICADA + alerta.eventId(), "1", RETENCION_DEDUPE)
                        .then(redis.opsForList().leftPush(RECIENTES, json))
                        .then(redis.opsForList().trim(RECIENTES, 0, tamanoHistorial - 1L)))
                .then();
    }

    @Override
    public Flux<AlertaEscalamiento> recientesDesde(UUID ultimoEventId) {
        return redis.opsForList().range(RECIENTES, 0, -1)
                .collectList()
                .flatMapMany(jsonMasRecientePrimero -> {
                    List<AlertaEscalamiento> cronologico = new ArrayList<>();
                    for (String json : jsonMasRecientePrimero) {
                        cronologico.add(leer(json));
                    }
                    Collections.reverse(cronologico);
                    int indice = -1;
                    for (int i = 0; i < cronologico.size(); i++) {
                        if (cronologico.get(i).eventId().equals(ultimoEventId)) {
                            indice = i;
                        }
                    }
                    return Flux.fromIterable(cronologico.subList(indice + 1, cronologico.size()));
                });
    }

    private AlertaEscalamiento leer(String json) {
        try {
            return objectMapper.readValue(json, AlertaEscalamiento.class);
        } catch (JsonProcessingException e) {
            throw new IllegalStateException("Alerta corrupta en el historial", e);
        }
    }
}
