package co.com.vidacruz.triage;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.apache.kafka.clients.consumer.ConsumerConfig;
import org.apache.kafka.clients.consumer.ConsumerRecord;
import org.apache.kafka.clients.consumer.KafkaConsumer;
import org.apache.kafka.common.serialization.StringDeserializer;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.r2dbc.core.DatabaseClient;
import org.springframework.test.web.reactive.server.WebTestClient;

import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.awaitility.Awaitility.await;

/** Verifica el outbox de punta a punta: API -> PostgreSQL -> relay -> Kafka. */
class EventosKafkaIT extends IntegracionBase {

    @Autowired
    WebTestClient client;

    @Autowired
    DatabaseClient db;

    @Autowired
    ObjectMapper mapper;

    @Test
    void publicaLosEventosDelPacienteEnOrdenConClavePacienteIdYSobreDocumentado() throws Exception {
        String traceId = "4bf92f3577b34da6a3ce929d0e0e4736";
        JsonNode creado = client.post().uri("/triage/pacientes")
                .header("traceparent", "00-" + traceId + "-00f067aa0ba902b7-01")
                .bodyValue(PacientesApiIT.cuerpo(95, 150, 95, 91, 37.0, 4, 15, "Dificultad para respirar"))
                .exchange().expectStatus().isCreated()
                .expectBody(JsonNode.class).returnResult().getResponseBody();
        String id = creado.get("id").asText();
        client.patch().uri("/triage/pacientes/{id}/estado", id).bodyValue(Map.of("estado", "EN_CONSULTA"))
                .exchange().expectStatus().isOk();
        client.patch().uri("/triage/pacientes/{id}/estado", id).bodyValue(Map.of("estado", "ALTA"))
                .exchange().expectStatus().isOk();

        List<ConsumerRecord<String, String>> recibidos = new ArrayList<>();
        try (KafkaConsumer<String, String> consumer = consumidor()) {
            consumer.subscribe(List.of("triaje.eventos"));
            await().atMost(Duration.ofSeconds(30)).until(() -> {
                consumer.poll(Duration.ofMillis(500)).forEach(r -> {
                    if (id.equals(r.key())) {
                        recibidos.add(r);
                    }
                });
                return recibidos.size() >= 3;
            });
        }

        assertThat(recibidos).extracting(r -> mapper.readTree(r.value()).get("eventType").asText())
                .containsExactly("paciente_registrado", "paciente_en_consulta", "paciente_alta");
        assertThat(recibidos).extracting(ConsumerRecord::partition).containsOnly(recibidos.getFirst().partition());

        JsonNode registrado = mapper.readTree(recibidos.getFirst().value());
        assertThat(registrado.get("eventId").asText()).isNotBlank();
        assertThat(registrado.get("eventVersion").asInt()).isEqualTo(1);
        assertThat(registrado.get("source").asText()).isEqualTo("ms-triage");
        assertThat(registrado.get("pacienteId").asText()).isEqualTo(id);
        assertThat(registrado.get("occurredAt").asText()).isNotBlank();
        assertThat(registrado.at("/data/nivel").asText()).isEqualTo("URGENTE");
        assertThat(registrado.at("/data/slaMinutos").asInt()).isEqualTo(10);
        assertThat(new String(recibidos.getFirst().headers().lastHeader("eventType").value()))
                .isEqualTo("paciente_registrado");

        // La traza de la petición HTTP continúa en el mensaje de Kafka, aunque lo publique el relay más tarde
        assertThat(new String(recibidos.getFirst().headers().lastHeader("traceparent").value()))
                .startsWith("00-" + traceId + "-");

        JsonNode alta = mapper.readTree(recibidos.get(2).value());
        assertThat(alta.at("/data/estadoAnterior").asText()).isEqualTo("EN_CONSULTA");
        assertThat(alta.at("/data/nivel").asText()).isEqualTo("URGENTE");

        // El outbox queda marcado como publicado
        await().atMost(Duration.ofSeconds(10)).untilAsserted(() ->
                assertThat(db.sql("SELECT count(*) AS n FROM outbox_eventos WHERE paciente_id = :id"
                                + " AND publicado_en IS NULL")
                        .bind("id", UUID.fromString(id))
                        .map(row -> row.get("n", Long.class)).one().block()).isZero());
    }

    private static KafkaConsumer<String, String> consumidor() {
        return new KafkaConsumer<>(Map.of(
                ConsumerConfig.BOOTSTRAP_SERVERS_CONFIG, KAFKA.getBootstrapServers(),
                ConsumerConfig.GROUP_ID_CONFIG, "it-" + UUID.randomUUID(),
                ConsumerConfig.AUTO_OFFSET_RESET_CONFIG, "earliest",
                ConsumerConfig.KEY_DESERIALIZER_CLASS_CONFIG, StringDeserializer.class,
                ConsumerConfig.VALUE_DESERIALIZER_CLASS_CONFIG, StringDeserializer.class));
    }
}
