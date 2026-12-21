package co.com.vidacruz.triage.r2dbc;

import co.com.vidacruz.triage.model.evento.EventoPendiente;
import co.com.vidacruz.triage.model.evento.EventoTriaje;
import co.com.vidacruz.triage.model.gateways.BandejaEventos;
import co.com.vidacruz.triage.model.gateways.BandejaEventosPendientes;
import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import io.micrometer.tracing.Span;
import io.micrometer.tracing.Tracer;
import io.r2dbc.postgresql.codec.Json;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.r2dbc.core.DatabaseClient;
import org.springframework.stereotype.Repository;
import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;

import java.util.LinkedHashMap;
import java.util.Map;
import java.util.UUID;

/**
 * Transactional outbox sobre PostgreSQL. Serializa los eventos en el sobre JSON común del topic.
 */
@Repository
public class OutboxR2dbcAdapter implements BandejaEventos, BandejaEventosPendientes {

    static final String SOURCE = "ms-triage";

    private final DatabaseClient db;
    private final ObjectMapper objectMapper;
    private final ObjectProvider<Tracer> tracer;

    public OutboxR2dbcAdapter(DatabaseClient db, ObjectMapper objectMapper, ObjectProvider<Tracer> tracer) {
        this.db = db;
        this.objectMapper = objectMapper;
        this.tracer = tracer;
    }

    @Override
    public Mono<Void> encolar(EventoTriaje evento) {
        return Mono.fromCallable(() -> serializar(evento))
                .flatMap(json -> {
                    String traceparent = traceparentActual();
                    DatabaseClient.GenericExecuteSpec spec = db.sql("""
                                    INSERT INTO outbox_eventos (event_id, paciente_id, tipo_evento, payload, traceparent)
                                    VALUES (:eventId, :pacienteId, :tipo, :payload, :traceparent)""")
                            .bind("eventId", evento.eventId())
                            .bind("pacienteId", evento.pacienteId())
                            .bind("tipo", evento.tipo().codigo())
                            .bind("payload", Json.of(json));
                    spec = traceparent == null ? spec.bindNull("traceparent", String.class)
                            : spec.bind("traceparent", traceparent);
                    return spec.then();
                });
    }

    @Override
    public Flux<EventoPendiente> tomarPendientes(int lote) {
        return db.sql("""
                        SELECT event_id, paciente_id, tipo_evento, payload::text AS payload, traceparent
                          FROM outbox_eventos
                         WHERE publicado_en IS NULL
                         ORDER BY secuencia
                         LIMIT :lote
                           FOR UPDATE SKIP LOCKED""")
                .bind("lote", lote)
                .map(row -> new EventoPendiente(
                        row.get("event_id", UUID.class),
                        row.get("paciente_id", UUID.class),
                        row.get("tipo_evento", String.class),
                        row.get("payload", String.class),
                        row.get("traceparent", String.class)))
                .all();
    }

    @Override
    public Mono<Void> marcarPublicado(UUID eventId) {
        return db.sql("UPDATE outbox_eventos SET publicado_en = now(), intentos = intentos + 1 WHERE event_id = :id")
                .bind("id", eventId)
                .then();
    }

    @Override
    public Mono<Void> registrarFallo(UUID eventId) {
        return db.sql("UPDATE outbox_eventos SET intentos = intentos + 1 WHERE event_id = :id")
                .bind("id", eventId)
                .then();
    }

    /**
     * Contexto W3C ({@code 00-traceId-spanId-flags}) del span activo: la petición HTTP que originó el evento.
     * Requiere {@code spring.reactor.context-propagation=auto} para que el span esté disponible en el operador.
     */
    private String traceparentActual() {
        Tracer t = tracer.getIfAvailable();
        Span span = t == null ? null : t.currentSpan();
        if (span == null) {
            return null;
        }
        boolean muestreado = Boolean.TRUE.equals(span.context().sampled());
        return "00-%s-%s-%s".formatted(span.context().traceId(), span.context().spanId(), muestreado ? "01" : "00");
    }

    private String serializar(EventoTriaje e) throws JsonProcessingException {
        Map<String, Object> sobre = new LinkedHashMap<>();
        sobre.put("eventId", e.eventId().toString());
        sobre.put("eventType", e.tipo().codigo());
        sobre.put("eventVersion", EventoTriaje.VERSION);
        sobre.put("occurredAt", e.occurredAt().toString());
        sobre.put("source", SOURCE);
        sobre.put("pacienteId", e.pacienteId().toString());
        sobre.put("data", e.data());
        return objectMapper.writeValueAsString(sobre);
    }
}
