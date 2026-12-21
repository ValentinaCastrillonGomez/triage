package co.com.vidacruz.triage.r2dbc;

import co.com.vidacruz.triage.model.evento.EventoPendiente;
import co.com.vidacruz.triage.model.evento.EventoTriaje;
import co.com.vidacruz.triage.model.gateways.BandejaEventos;
import co.com.vidacruz.triage.model.gateways.BandejaEventosPendientes;
import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import io.r2dbc.postgresql.codec.Json;
import lombok.RequiredArgsConstructor;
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
@RequiredArgsConstructor
public class OutboxR2dbcAdapter implements BandejaEventos, BandejaEventosPendientes {

    static final String SOURCE = "ms-triage";

    private final DatabaseClient db;
    private final ObjectMapper objectMapper;

    @Override
    public Mono<Void> encolar(EventoTriaje evento) {
        return Mono.fromCallable(() -> serializar(evento))
                .flatMap(json -> db.sql("""
                                INSERT INTO outbox_eventos (event_id, paciente_id, tipo_evento, payload)
                                VALUES (:eventId, :pacienteId, :tipo, :payload)""")
                        .bind("eventId", evento.eventId())
                        .bind("pacienteId", evento.pacienteId())
                        .bind("tipo", evento.tipo().codigo())
                        .bind("payload", Json.of(json))
                        .then());
    }

    @Override
    public Flux<EventoPendiente> tomarPendientes(int lote) {
        return db.sql("""
                        SELECT event_id, paciente_id, tipo_evento, payload::text AS payload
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
                        row.get("payload", String.class)))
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
