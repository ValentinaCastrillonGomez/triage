package co.com.vidacruz.asistente;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.test.web.reactive.server.WebTestClient;

import java.time.Duration;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.awaitility.Awaitility.await;

class ApplicationIT extends IntegracionBase {

    @Autowired
    WebTestClient client;

    @Test
    void readinessUpCuandoRedisYElCorpusEstanListos() {
        await().atMost(Duration.ofSeconds(20)).untilAsserted(() ->
                client.get().uri("/actuator/health/readiness").exchange()
                        .expectStatus().isOk()
                        .expectBody().jsonPath("$.status").isEqualTo("UP"));
    }

    @Test
    void livenessUp() {
        client.get().uri("/actuator/health/liveness").exchange().expectStatus().isOk();
    }

    @Test
    void exponeMetricasDelAsistenteYLatenciaDelLlm() {
        await().atMost(Duration.ofSeconds(20)).untilAsserted(() ->
                client.get().uri("/actuator/health/readiness").exchange().expectStatus().isOk());
        client.post().uri("/asistente/consulta")
                .bodyValue(Map.of("pregunta", "¿Cuáles son las medidas iniciales ante una crisis hipertensiva?"))
                .exchange().expectStatus().isOk();

        client.get().uri("/actuator/prometheus").exchange()
                .expectStatus().isOk()
                .expectBody(String.class).value(cuerpo -> assertThat(cuerpo)
                        .contains("asistente_llm_latencia_seconds_count{")
                        .contains("operacion=\"chat\"")
                        .contains("operacion=\"embedding\"")
                        .containsPattern("asistente_consultas_total\\{[^}]*resultado=\"RESPONDIDA\"[^}]*} [1-9]")
                        .contains("asistente_alertas_total{"));
    }
}
