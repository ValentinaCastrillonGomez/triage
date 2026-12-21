package co.com.vidacruz.asistente;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.apache.kafka.clients.consumer.ConsumerConfig;
import org.apache.kafka.clients.consumer.KafkaConsumer;
import org.apache.kafka.clients.producer.KafkaProducer;
import org.apache.kafka.clients.producer.ProducerConfig;
import org.apache.kafka.clients.producer.ProducerRecord;
import org.apache.kafka.common.serialization.StringDeserializer;
import org.apache.kafka.common.serialization.StringSerializer;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.core.ParameterizedTypeReference;
import org.springframework.data.redis.core.ReactiveStringRedisTemplate;
import org.springframework.http.MediaType;
import org.springframework.http.codec.ServerSentEvent;
import org.springframework.test.web.reactive.server.WebTestClient;
import reactor.core.publisher.Flux;
import reactor.test.StepVerifier;

import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.awaitility.Awaitility.await;

@DisplayName("RF-04 B vista de urgencias desde Kafka y RF-06 alertas")
class EventosTriajeIT extends IntegracionBase {

    private static KafkaProducer<String, String> productor;

    @Autowired
    WebTestClient client;

    @Autowired
    ObjectMapper mapper;

    @Autowired
    ReactiveStringRedisTemplate redis;

    @BeforeAll
    static void crearProductor() {
        productor = new KafkaProducer<>(Map.of(
                ProducerConfig.BOOTSTRAP_SERVERS_CONFIG, KAFKA.getBootstrapServers(),
                ProducerConfig.KEY_SERIALIZER_CLASS_CONFIG, StringSerializer.class,
                ProducerConfig.VALUE_SERIALIZER_CLASS_CONFIG, StringSerializer.class));
    }

    @AfterAll
    static void cerrarProductor() {
        productor.close();
    }

    private static String evento(UUID eventId, String tipo, UUID paciente, String nivel, Map<String, Object> extra) {
        Map<String, Object> data = new LinkedHashMap<>(extra);
        data.put("nivel", nivel);
        try {
            return new ObjectMapper().writeValueAsString(Map.of(
                    "eventId", eventId.toString(), "eventType", tipo, "eventVersion", 1,
                    "occurredAt", Instant.now().toString(), "source", "ms-triage",
                    "pacienteId", paciente.toString(), "data", data));
        } catch (Exception e) {
            throw new IllegalStateException(e);
        }
    }

    private static void publicar(UUID paciente, String json) throws Exception {
        productor.send(new ProducerRecord<>("triaje.eventos", paciente.toString(), json)).get();
    }

    private static void publicar(String tipo, UUID paciente, String nivel) throws Exception {
        publicar(paciente, evento(UUID.randomUUID(), tipo, paciente, nivel, Map.of()));
    }

    private JsonNode estado() {
        return client.get().uri("/asistente/estado-urgencias").exchange().expectStatus().isOk()
                .expectBody(JsonNode.class).returnResult().getResponseBody();
    }

    @Test
    void reconstruyeLosActivosPorNivelDesdeLosEventosConDuplicadosYDesorden() throws Exception {
        await().atMost(Duration.ofSeconds(30)).until(() -> estado() != null);
        JsonNode antes = estado();
        long criticosAntes = antes.at("/activosPorNivel/CRITICO").asLong();
        long urgentesAntes = antes.at("/activosPorNivel/URGENTE").asLong();
        long totalAntes = antes.get("totalActivos").asLong();

        UUID p1 = UUID.randomUUID();
        UUID p2 = UUID.randomUUID();
        UUID p3 = UUID.randomUUID();
        publicar("paciente_registrado", p1, "CRITICO");
        publicar("paciente_registrado", p2, "CRITICO");
        publicar("paciente_registrado", p3, "URGENTE");
        publicar("paciente_registrado", p1, "CRITICO");   // duplicado
        publicar("paciente_en_consulta", p1, "CRITICO");  // sigue activo
        publicar("paciente_alta", p2, "CRITICO");         // sale de los activos
        publicar("paciente_registrado", p2, "CRITICO");   // atrasado: no debe reactivarlo

        await().atMost(Duration.ofSeconds(30)).untilAsserted(() -> {
            JsonNode ahora = estado();
            assertThat(ahora.at("/activosPorNivel/CRITICO").asLong()).isEqualTo(criticosAntes + 1);
            assertThat(ahora.at("/activosPorNivel/URGENTE").asLong()).isEqualTo(urgentesAntes + 1);
            assertThat(ahora.get("totalActivos").asLong()).isEqualTo(totalAntes + 2);
            assertThat(ahora.get("actualizadoEn").asText()).isNotBlank();
        });
    }

    @Test
    void unMensajeInvalidoVaALaDlqYNoDetieneElConsumo() throws Exception {
        UUID clave = UUID.randomUUID();
        publicar(clave, "{esto no es json");
        UUID valido = UUID.randomUUID();
        JsonNode antes = estado();
        publicar("paciente_registrado", valido, "NO_URGENTE");

        List<String> enDlq = new ArrayList<>();
        try (KafkaConsumer<String, String> consumer = new KafkaConsumer<>(Map.of(
                ConsumerConfig.BOOTSTRAP_SERVERS_CONFIG, KAFKA.getBootstrapServers(),
                ConsumerConfig.GROUP_ID_CONFIG, "it-dlq-" + UUID.randomUUID(),
                ConsumerConfig.AUTO_OFFSET_RESET_CONFIG, "earliest",
                ConsumerConfig.KEY_DESERIALIZER_CLASS_CONFIG, StringDeserializer.class,
                ConsumerConfig.VALUE_DESERIALIZER_CLASS_CONFIG, StringDeserializer.class))) {
            consumer.subscribe(List.of("triaje.eventos.dlq"));
            await().atMost(Duration.ofSeconds(30)).until(() -> {
                consumer.poll(Duration.ofMillis(500)).forEach(r -> {
                    if (clave.toString().equals(r.key())) {
                        enDlq.add(new String(r.headers().lastHeader("error").value()));
                    }
                });
                return !enDlq.isEmpty();
            });
        }
        assertThat(enDlq.getFirst()).contains("JSON inválido");
        await().atMost(Duration.ofSeconds(30)).untilAsserted(() ->
                assertThat(estado().at("/activosPorNivel/NO_URGENTE").asLong())
                        .isEqualTo(antes.at("/activosPorNivel/NO_URGENTE").asLong() + 1));
    }

    @Test
    void escalamientoGeneraUnaSolaAlertaPorSseYWebhookAunqueElEventoLlegueDuplicado() throws Exception {
        Flux<ServerSentEvent<String>> stream = client.get().uri("/alertas/stream")
                .accept(MediaType.TEXT_EVENT_STREAM).exchange()
                .expectStatus().isOk()
                .returnResult(new ParameterizedTypeReference<ServerSentEvent<String>>() {
                })
                .getResponseBody();

        UUID paciente = UUID.randomUUID();
        UUID eventId = UUID.randomUUID();
        String escalado = evento(eventId, "paciente_escalado", paciente, "CRITICO",
                Map.of("slaMinutos", 5, "minutosEsperando", 6.4, "fechaEscalamiento", Instant.now().toString()));

        StepVerifier.create(stream.filter(e -> "paciente_escalado".equals(e.event())).take(1))
                .then(() -> {
                    try {
                        publicar(paciente, escalado);
                        publicar(paciente, escalado); // re-entrega del mismo evento
                    } catch (Exception e) {
                        throw new IllegalStateException(e);
                    }
                })
                .assertNext(sse -> {
                    assertThat(sse.id()).isEqualTo(eventId.toString());
                    assertThat(sse.data()).contains(paciente.toString()).contains("\"nivel\":\"CRITICO\"")
                            .contains("SLA 5 min");
                })
                .thenCancel()
                .verify(Duration.ofSeconds(30));

        await().atMost(Duration.ofSeconds(15)).untilAsserted(() ->
                assertThat(WEBHOOK_RECIBIDOS.stream().filter(b -> b.contains(paciente.toString()))).hasSize(1));
        String cuerpo = WEBHOOK_RECIBIDOS.stream().filter(b -> b.contains(paciente.toString())).findFirst().orElseThrow();
        JsonNode json = mapper.readTree(cuerpo);
        assertThat(json.get("text").asText()).contains("CRITICO").contains("6.4 min");
        assertThat(json.get("content").asText()).isEqualTo(json.get("text").asText());
        assertThat(cuerpo).doesNotContain("nombre");

        // La alerta se registra en el historial justo después de notificar al webhook
        await().atMost(Duration.ofSeconds(10)).until(() -> Boolean.TRUE.equals(redis.opsForList()
                .range("alertas:recientes", 0, -1).any(entrada -> entrada.contains(eventId.toString())).block()));

        // Un cliente que se reconecta con un Last-Event-ID desconocido recibe el historial reciente
        Flux<ServerSentEvent<String>> reconexion = client.get().uri("/alertas/stream")
                .header("Last-Event-ID", UUID.randomUUID().toString())
                .accept(MediaType.TEXT_EVENT_STREAM).exchange()
                .returnResult(new ParameterizedTypeReference<ServerSentEvent<String>>() {
                })
                .getResponseBody();
        StepVerifier.create(reconexion.filter(e -> eventId.toString().equals(e.id())).take(1))
                .expectNextCount(1)
                .thenCancel()
                .verify(Duration.ofSeconds(10));
    }
}
