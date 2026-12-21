package co.com.vidacruz.triage;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.test.web.reactive.server.WebTestClient;

import static org.assertj.core.api.Assertions.assertThat;

class ApplicationIT extends IntegracionBase {

    @Autowired
    WebTestClient client;

    @Test
    void readinessUpConBaseDeDatos() {
        client.get().uri("/actuator/health/readiness").exchange()
                .expectStatus().isOk()
                .expectBody().jsonPath("$.status").isEqualTo("UP");
    }

    @Test
    void exponeMetricasDeNegocioEnPrometheus() {
        client.post().uri("/triage/pacientes")
                .bodyValue(PacientesApiIT.cuerpo(130, 180, 110, 97, 36.8, 8, 15, "Dolor torácico"))
                .exchange().expectStatus().isCreated();

        client.get().uri("/actuator/prometheus").exchange()
                .expectStatus().isOk()
                .expectBody(String.class).value(cuerpo -> assertThat(cuerpo)
                        .containsPattern("triage_clasificaciones_total\\{[^}]*nivel=\"CRITICO\"[^}]*} [1-9]")
                        .contains("triage_escalamientos_total{")
                        .contains("triage_transiciones_total{"));
    }

    @Test
    void livenessUp() {
        client.get().uri("/actuator/health/liveness").exchange()
                .expectStatus().isOk();
    }
}
