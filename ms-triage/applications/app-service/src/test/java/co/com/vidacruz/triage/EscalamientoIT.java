package co.com.vidacruz.triage;

import co.com.vidacruz.triage.model.paciente.Paciente;
import co.com.vidacruz.triage.usecase.sla.EscalarPacientesVencidosUseCase;
import com.fasterxml.jackson.databind.JsonNode;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.r2dbc.core.DatabaseClient;
import org.springframework.test.web.reactive.server.WebTestClient;
import reactor.core.publisher.Mono;

import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.stream.IntStream;

import static org.assertj.core.api.Assertions.assertThat;

@DisplayName("RF-03 / RN-03 escalamiento por SLA")
class EscalamientoIT extends IntegracionBase {

    private static final Map<String, Object> E1 = PacientesApiIT.cuerpo(130, 180, 110, 97, 36.8, 8, 15, "Dolor torácico");
    private static final Map<String, Object> E4 = PacientesApiIT.cuerpo(72, 120, 80, 99, 36.5, 2, 15, "Herida");

    @Autowired
    WebTestClient client;

    @Autowired
    DatabaseClient db;

    @Autowired
    EscalarPacientesVencidosUseCase escalar;

    private UUID registrarHace(Map<String, Object> body, Duration antiguedad) {
        JsonNode r = client.post().uri("/triage/pacientes").bodyValue(body).exchange()
                .expectStatus().isCreated().expectBody(JsonNode.class).returnResult().getResponseBody();
        UUID id = UUID.fromString(r.get("id").asText());
        Instant fecha = Instant.now().minus(antiguedad);
        db.sql("UPDATE pacientes SET fecha_registro = :f, fecha_cambio_estado = :f WHERE id = :id")
                .bind("f", fecha).bind("id", id).then().block();
        return id;
    }

    private List<UUID> escalarAhora() {
        return escalar.ejecutar(500).block().stream().map(Paciente::id).toList();
    }

    private long contar(String sql, UUID id) {
        return db.sql(sql).bind("id", id).map(row -> row.get(0, Long.class)).one().block();
    }

    private long auditoriasDeEscalamiento(UUID id) {
        return contar("SELECT count(*) FROM auditoria_clinica WHERE paciente_id = :id AND tipo_evento = 'ESCALAMIENTO'", id);
    }

    private long eventosDeEscalamiento(UUID id) {
        return contar("SELECT count(*) FROM outbox_eventos WHERE paciente_id = :id AND tipo_evento = 'paciente_escalado'", id);
    }

    @Test
    void escalaUnaSolaVezAunqueSeEvalueVariasVeces() {
        UUID id = registrarHace(E1, Duration.ofMinutes(6)); // CRITICO, SLA 5 min

        assertThat(escalarAhora()).contains(id);
        assertThat(escalarAhora()).doesNotContain(id);
        assertThat(escalarAhora()).doesNotContain(id);

        assertThat(auditoriasDeEscalamiento(id)).isEqualTo(1);
        assertThat(eventosDeEscalamiento(id)).isEqualTo(1);

        client.get().uri("/triage/pacientes/{id}", id).exchange()
                .expectStatus().isOk()
                .expectBody()
                .jsonPath("$.estado").isEqualTo("REGISTRADO")
                .jsonPath("$.flags.escalado").isEqualTo(true)
                .jsonPath("$.flags.fechaEscalamiento").isNotEmpty();

        client.get().uri("/triage/pacientes/{id}/auditoria", id).exchange()
                .expectBody()
                .jsonPath("$[1].tipoEvento").isEqualTo("ESCALAMIENTO")
                .jsonPath("$[1].estadoAnterior").isEqualTo("REGISTRADO")
                .jsonPath("$[1].estadoNuevo").isEqualTo("REGISTRADO");
    }

    @Test
    void noEscalaAntesDeVencerElSla() {
        UUID id = registrarHace(E4, Duration.ofMinutes(30)); // NO_URGENTE, SLA 60 min
        assertThat(escalarAhora()).doesNotContain(id);
        assertThat(eventosDeEscalamiento(id)).isZero();
    }

    @Test
    void nuncaEscalaPacientesEnConsultaOEnAlta() {
        UUID enConsulta = registrarHace(E1, Duration.ofMinutes(30));
        UUID enAlta = registrarHace(E1, Duration.ofMinutes(30));
        client.patch().uri("/triage/pacientes/{id}/estado", enConsulta).bodyValue(Map.of("estado", "EN_CONSULTA"))
                .exchange().expectStatus().isOk();
        client.patch().uri("/triage/pacientes/{id}/estado", enAlta).bodyValue(Map.of("estado", "ALTA"))
                .exchange().expectStatus().isOk();

        assertThat(escalarAhora()).doesNotContain(enConsulta, enAlta);
        assertThat(auditoriasDeEscalamiento(enConsulta)).isZero();
        assertThat(auditoriasDeEscalamiento(enAlta)).isZero();
    }

    @Test
    void dosEvaluacionesConcurrentesComoDosReplicasNoDuplicanEscalamientos() {
        List<UUID> ids = IntStream.range(0, 8).mapToObj(i -> registrarHace(E1, Duration.ofMinutes(10))).toList();

        List<UUID> escaladosPorAlguna = new ArrayList<>();
        Mono.zip(escalar.ejecutar(500), escalar.ejecutar(500))
                .doOnNext(t -> {
                    t.getT1().forEach(p -> escaladosPorAlguna.add(p.id()));
                    t.getT2().forEach(p -> escaladosPorAlguna.add(p.id()));
                })
                .block();

        for (UUID id : ids) {
            assertThat(escaladosPorAlguna.stream().filter(id::equals).count()).as("paciente %s", id).isEqualTo(1);
            assertThat(auditoriasDeEscalamiento(id)).isEqualTo(1);
            assertThat(eventosDeEscalamiento(id)).isEqualTo(1);
        }
    }
}
