package co.com.vidacruz.asistente;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.core.ParameterizedTypeReference;
import org.springframework.http.MediaType;
import org.springframework.http.codec.ServerSentEvent;
import org.springframework.test.web.reactive.server.WebTestClient;

import java.time.Duration;
import java.util.Map;

import static org.awaitility.Awaitility.await;

@DisplayName("Autenticación por API key y autorización por rol")
class SeguridadIT extends IntegracionBase {

    private static final Map<String, String> PREGUNTA =
            Map.of("pregunta", "¿Cuáles son las medidas iniciales ante una crisis hipertensiva?");

    @Autowired
    WebTestClient client;

    private WebTestClient con(String apiKey) {
        return client.mutate().defaultHeaders(h -> {
            h.remove("X-API-Key");
            if (apiKey != null) {
                h.set("X-API-Key", apiKey);
            }
        }).build();
    }

    @BeforeEach
    void listo() {
        await().atMost(Duration.ofSeconds(20)).untilAsserted(() ->
                con(null).get().uri("/actuator/health/readiness").exchange().expectStatus().isOk());
    }

    @Test
    void sinApiKeyOConClaveInvalidaResponde401() {
        con(null).post().uri("/asistente/consulta").bodyValue(PREGUNTA).exchange()
                .expectStatus().isUnauthorized()
                .expectHeader().contentType(MediaType.APPLICATION_PROBLEM_JSON)
                .expectBody().jsonPath("$.title").isEqualTo("No autenticado");
        con("clave-inexistente").get().uri("/asistente/estado-urgencias").exchange()
                .expectStatus().isUnauthorized();
    }

    @Test
    void soloMedicoYAdminConsultanProtocolos() {
        con(ClienteConApiKey.ENFERMERIA).post().uri("/asistente/consulta").bodyValue(PREGUNTA).exchange()
                .expectStatus().isForbidden()
                .expectBody().jsonPath("$.title").isEqualTo("Sin permiso");
        con(ClienteConApiKey.MEDICO).post().uri("/asistente/consulta").bodyValue(PREGUNTA).exchange()
                .expectStatus().isOk();
    }

    @Test
    void enfermeriaVeElEstadoDeLaUrgencia() {
        con(ClienteConApiKey.ENFERMERIA).get().uri("/asistente/estado-urgencias").exchange().expectStatus().isOk();
    }

    @Test
    void elStreamSseAceptaLaClaveComoQueryParamPorqueEventSourceNoEnviaHeaders() {
        con(null).get().uri("/alertas/stream?apiKey=" + ClienteConApiKey.ENFERMERIA)
                .accept(MediaType.TEXT_EVENT_STREAM).exchange()
                .expectStatus().isOk()
                .returnResult(new ParameterizedTypeReference<ServerSentEvent<String>>() {
                })
                .getResponseBody().take(1).blockFirst(Duration.ofSeconds(5));
        con(null).get().uri("/alertas/stream").accept(MediaType.TEXT_EVENT_STREAM).exchange()
                .expectStatus().isUnauthorized();
    }

    @Test
    void elQueryParamNoSeAceptaFueraDelStream() {
        con(null).get().uri("/asistente/estado-urgencias?apiKey=" + ClienteConApiKey.ADMIN).exchange()
                .expectStatus().isUnauthorized();
    }

    @Test
    void probesPublicasYMetricasSoloAdmin() {
        con(null).get().uri("/actuator/health/liveness").exchange().expectStatus().isOk();
        con(null).get().uri("/actuator/prometheus").exchange().expectStatus().isUnauthorized();
        con(ClienteConApiKey.MEDICO).get().uri("/actuator/prometheus").exchange().expectStatus().isForbidden();
    }
}
