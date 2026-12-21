package co.com.vidacruz.triage;

import com.fasterxml.jackson.databind.JsonNode;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.HttpMethod;
import org.springframework.http.MediaType;
import org.springframework.test.web.reactive.server.WebTestClient;

import java.util.Map;
import java.util.UUID;

@DisplayName("Autenticación por API key y autorización por rol")
class SeguridadIT extends IntegracionBase {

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

    @Test
    void sinApiKeyResponde401ConProblemDetail() {
        con(null).get().uri("/triage/pacientes/{id}", UUID.randomUUID()).exchange()
                .expectStatus().isUnauthorized()
                .expectHeader().contentType(MediaType.APPLICATION_PROBLEM_JSON)
                .expectHeader().valueMatches("WWW-Authenticate", "ApiKey.*X-API-Key.*")
                .expectBody()
                .jsonPath("$.status").isEqualTo(401)
                .jsonPath("$.title").isEqualTo("No autenticado");
    }

    @Test
    void apiKeyInvalidaResponde401() {
        con("clave-que-no-existe").get().uri("/triage/pacientes/{id}", UUID.randomUUID()).exchange()
                .expectStatus().isUnauthorized();
    }

    @Test
    void lasProbesSonPublicasPeroLasMetricasNo() {
        con(null).get().uri("/actuator/health/readiness").exchange().expectStatus().isOk();
        con(null).get().uri("/actuator/health/liveness").exchange().expectStatus().isOk();
        con(null).get().uri("/actuator/prometheus").exchange().expectStatus().isUnauthorized();
        con(ClienteConApiKey.ENFERMERIA).get().uri("/actuator/prometheus").exchange().expectStatus().isForbidden();
    }

    @ParameterizedTest(name = "{0} {1} con rol {2} -> {3}")
    @CsvSource({
            "POST,/triage/pacientes,ENFERMERIA,201",
            "POST,/triage/pacientes,MEDICO,403",
            "POST,/triage/pacientes,ADMIN,201",
            "GET,/triage/reportes/operacion?desde=2026-01-01&hasta=2026-01-02,ENFERMERIA,403",
            "GET,/triage/reportes/operacion?desde=2026-01-01&hasta=2026-01-02,MEDICO,403",
            "GET,/triage/reportes/operacion?desde=2026-01-01&hasta=2026-01-02,ADMIN,200"})
    void matrizDeAutorizacion(HttpMethod metodo, String ruta, String rol, int esperado) {
        String clave = switch (rol) {
            case "ENFERMERIA" -> ClienteConApiKey.ENFERMERIA;
            case "MEDICO" -> ClienteConApiKey.MEDICO;
            default -> ClienteConApiKey.ADMIN;
        };
        WebTestClient.RequestBodySpec solicitud = con(clave).method(metodo).uri(ruta);
        if (metodo == HttpMethod.POST) {
            solicitud.bodyValue(PacientesApiIT.cuerpo(72, 120, 80, 99, 36.5, 2, 15, "Herida"));
        }
        solicitud.exchange().expectStatus().isEqualTo(esperado);
    }

    @Test
    void enfermeriaYMedicoPuedenCambiarEstadoYConsultar() {
        String id = con(ClienteConApiKey.ENFERMERIA).post().uri("/triage/pacientes")
                .bodyValue(PacientesApiIT.cuerpo(72, 120, 80, 99, 36.5, 2, 15, "Herida")).exchange()
                .expectStatus().isCreated()
                .expectBody(JsonNode.class).returnResult().getResponseBody()
                .get("id").asText();

        con(ClienteConApiKey.MEDICO).patch().uri("/triage/pacientes/{id}/estado", id)
                .bodyValue(Map.of("estado", "EN_CONSULTA")).exchange().expectStatus().isOk();
        con(ClienteConApiKey.MEDICO).get().uri("/triage/pacientes/{id}", id).exchange().expectStatus().isOk();
        con(ClienteConApiKey.ENFERMERIA).get().uri("/triage/pacientes/{id}/auditoria", id).exchange()
                .expectStatus().isOk();
    }
}
