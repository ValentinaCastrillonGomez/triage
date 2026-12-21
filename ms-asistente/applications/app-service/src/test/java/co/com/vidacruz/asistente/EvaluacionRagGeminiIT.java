package co.com.vidacruz.asistente;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.reactive.AutoConfigureWebTestClient;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.web.reactive.server.WebTestClient;

import java.time.Duration;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.awaitility.Awaitility.await;

/**
 * Evaluación contra el proveedor real (Gemini): las 3 consultas de ejemplo con el umbral calibrado.
 * Solo corre si existe la variable de entorno {@code GEMINI_API_KEY}; en CI sin credenciales se omite.
 */
@DisplayName("Evaluación RAG con Gemini real")
@EnabledIfEnvironmentVariable(named = "GEMINI_API_KEY", matches = ".+")
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT, properties = {
        ClienteConApiKey.PROPIEDAD,
        "asistente.kafka.habilitado=false",
        "logging.structured.format.console="
})
@AutoConfigureWebTestClient(timeout = "60s")
@Import(ClienteConApiKey.class)
class EvaluacionRagGeminiIT {

    @DynamicPropertySource
    static void propiedades(DynamicPropertyRegistry r) {
        r.add("spring.data.redis.host", IntegracionBase.REDIS::getHost);
        r.add("spring.data.redis.port", () -> IntegracionBase.REDIS.getMappedPort(6379));
    }

    @Autowired
    WebTestClient client;

    @BeforeEach
    void corpusIndexado() {
        await().atMost(Duration.ofSeconds(60)).untilAsserted(() ->
                client.get().uri("/actuator/health/readiness").exchange().expectStatus().isOk());
    }

    private WebTestClient.BodyContentSpec consultar(String pregunta) {
        return client.post().uri("/asistente/consulta").bodyValue(Map.of("pregunta", pregunta)).exchange()
                .expectStatus().isOk().expectBody();
    }

    @Test
    void crisisHipertensivaCitaPROTO001() {
        consultar("¿Cuáles son las medidas iniciales ante una crisis hipertensiva?")
                .jsonPath("$.fuentes[*].protocolo").value(p -> assertThat(p.toString()).contains("PROTO-001"))
                .jsonPath("$.respuesta").value(r -> assertThat(r.toString().toLowerCase()).contains("25"));
    }

    @Test
    void antibioticoEnSepsisCitaPROTO002() {
        consultar("¿Cuándo se administra el primer antibiótico en sepsis?")
                .jsonPath("$.fuentes[*].protocolo").value(p -> assertThat(p.toString()).contains("PROTO-002"))
                .jsonPath("$.respuesta").value(r -> assertThat(r.toString().toLowerCase()).contains("primera hora"));
    }

    @Test
    void diabetesTipo2NoTieneProtocolo() {
        consultar("¿Cuál es el tratamiento de primera línea para la diabetes tipo 2?")
                .jsonPath("$.respuesta").isEqualTo(ConsultaRagIT.AVISO)
                .jsonPath("$.fuentes.length()").isEqualTo(0);
    }
}
