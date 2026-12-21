package co.com.vidacruz.triage;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.test.web.reactive.server.WebTestClient;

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
    void livenessUp() {
        client.get().uri("/actuator/health/liveness").exchange()
                .expectStatus().isOk();
    }
}
