package co.com.vidacruz.triage;

import com.fasterxml.jackson.databind.JsonNode;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.r2dbc.core.DatabaseClient;
import org.springframework.test.web.reactive.server.WebTestClient;
import reactor.test.StepVerifier;

import java.util.LinkedHashMap;
import java.util.Map;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;

class PacientesApiIT extends IntegracionBase {

    @Autowired
    WebTestClient client;

    @Autowired
    DatabaseClient db;

    static Map<String, Object> cuerpo(int fc, int sis, int dia, int spo2, double temp, int dolor, int gcs,
                                      String queja) {
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("nombreCompleto", "Paciente de Prueba");
        m.put("edad", 45);
        m.put("frecuenciaCardiaca", fc);
        m.put("presionSistolica", sis);
        m.put("presionDiastolica", dia);
        m.put("spo2", spo2);
        m.put("temperatura", temp);
        m.put("dolor", dolor);
        m.put("gcs", gcs);
        m.put("quejaPrincipal", queja);
        return m;
    }

    static Map<String, Object> e4() {
        return cuerpo(72, 120, 80, 99, 36.5, 2, 15, "Herida por cortar");
    }

    UUID registrar(Map<String, Object> body) {
        JsonNode r = client.post().uri("/triage/pacientes").bodyValue(body).exchange()
                .expectStatus().isCreated()
                .expectBody(JsonNode.class).returnResult().getResponseBody();
        return UUID.fromString(r.get("id").asText());
    }

    WebTestClient.ResponseSpec cambiarEstado(UUID id, String estado) {
        return client.patch().uri("/triage/pacientes/{id}/estado", id)
                .bodyValue(Map.of("estado", estado)).exchange();
    }

    @Nested
    @DisplayName("RF-01 registro y clasificación")
    class Registro {

        @ParameterizedTest(name = "{0} -> {9} (SLA {10})")
        @CsvSource(delimiter = '|', textBlock = """
                E1 | 130 | 180 | 110 | 97 | 36.8 | 8 | 15 | Dolor torácico           | CRITICO      | 5
                E2 |  95 | 150 |  95 | 91 | 37.0 | 4 | 15 | Dificultad para respirar | URGENTE      | 10
                E3 |  88 | 130 |  85 | 98 | 38.2 | 6 | 15 | Fiebre                   | URGENTE_2    | 30
                E4 |  72 | 120 |  80 | 99 | 36.5 | 2 | 15 | Herida por cortar        | NO_URGENTE   | 60
                E5 |  70 | 115 |  75 | 99 | 36.4 | 0 | 15 | Renovación de recetario  | NO_URGENTE_2 | 120
                E6 |  35 |  80 |  50 | 85 | 35.9 | 0 |  6 | Inconsciente             | CRITICO      | 5
                """)
        void registraYClasificaLosCasosDeReferencia(String caso, int fc, int sis, int dia, int spo2, double temp,
                                                    int dolor, int gcs, String queja, String nivel, int sla) {
            client.post().uri("/triage/pacientes").bodyValue(cuerpo(fc, sis, dia, spo2, temp, dolor, gcs, queja))
                    .exchange()
                    .expectStatus().isCreated()
                    .expectHeader().valueMatches("Location", ".*/triage/pacientes/[0-9a-f-]{36}")
                    .expectBody()
                    .jsonPath("$.id").isNotEmpty()
                    .jsonPath("$.nivel").isEqualTo(nivel)
                    .jsonPath("$.slaMinutos").isEqualTo(sla)
                    .jsonPath("$.estado").isEqualTo("REGISTRADO")
                    .jsonPath("$.fechaRegistro").value(v -> assertThat(v.toString())
                            .matches("\\d{4}-\\d{2}-\\d{2}T\\d{2}:\\d{2}:\\d{2}(\\.\\d+)?Z"));
        }

        @Test
        void valorFueraDeRangoResponde400IndicandoElCampo() {
            Map<String, Object> body = e4();
            body.put("spo2", 105);
            client.post().uri("/triage/pacientes").bodyValue(body).exchange()
                    .expectStatus().isBadRequest()
                    .expectHeader().contentType(MediaType.APPLICATION_PROBLEM_JSON)
                    .expectBody()
                    .jsonPath("$.status").isEqualTo(400)
                    .jsonPath("$.errores[0].campo").isEqualTo("spo2")
                    .jsonPath("$.errores[0].mensaje").value(m -> assertThat(m.toString()).contains("70 y 100"))
                    .jsonPath("$.detail").value(d -> assertThat(d.toString()).contains("spo2"));
        }

        @Test
        void diastolicaMayorOIgualQueSistolicaEs400() {
            Map<String, Object> body = e4();
            body.put("presionDiastolica", 120);
            client.post().uri("/triage/pacientes").bodyValue(body).exchange()
                    .expectStatus().isBadRequest()
                    .expectBody().jsonPath("$.errores[0].campo").isEqualTo("presionDiastolica");
        }

        @Test
        void campoFaltanteEs400() {
            Map<String, Object> body = e4();
            body.remove("gcs");
            client.post().uri("/triage/pacientes").bodyValue(body).exchange()
                    .expectStatus().isBadRequest()
                    .expectBody().jsonPath("$.errores[0].campo").isEqualTo("gcs");
        }

        @Test
        void jsonMalFormadoEs400() {
            client.post().uri("/triage/pacientes").contentType(MediaType.APPLICATION_JSON)
                    .bodyValue("{\"edad\": \"cuarenta\"}").exchange()
                    .expectStatus().isBadRequest()
                    .expectBody().jsonPath("$.title").isEqualTo("Solicitud inválida");
        }
    }

    @Nested
    @DisplayName("RF-02 flujo de estados y RN-04 auditoría")
    class FlujoDeEstados {

        @Test
        void flujoCompletoRegistradoEnConsultaAlta() {
            UUID id = registrar(e4());

            cambiarEstado(id, "EN_CONSULTA").expectStatus().isOk()
                    .expectBody().jsonPath("$.estado").isEqualTo("EN_CONSULTA")
                    .jsonPath("$.tiempoEnEstadoActualMinutos").isNumber();
            cambiarEstado(id, "ALTA").expectStatus().isOk()
                    .expectBody().jsonPath("$.estado").isEqualTo("ALTA");

            client.get().uri("/triage/pacientes/{id}/auditoria", id).exchange()
                    .expectStatus().isOk()
                    .expectBody()
                    .jsonPath("$.length()").isEqualTo(3)
                    .jsonPath("$[0].tipoEvento").isEqualTo("REGISTRO")
                    .jsonPath("$[0].estadoAnterior").doesNotExist()
                    .jsonPath("$[0].estadoNuevo").isEqualTo("REGISTRADO")
                    .jsonPath("$[1].tipoEvento").isEqualTo("ENTRADA_CONSULTA")
                    .jsonPath("$[1].estadoAnterior").isEqualTo("REGISTRADO")
                    .jsonPath("$[1].estadoNuevo").isEqualTo("EN_CONSULTA")
                    .jsonPath("$[2].tipoEvento").isEqualTo("ALTA")
                    .jsonPath("$[2].estadoAnterior").isEqualTo("EN_CONSULTA")
                    .jsonPath("$[2].timestamp").isNotEmpty()
                    .jsonPath("$[2].pacienteId").isEqualTo(id.toString());
        }

        @Test
        void altaDirectaDesdeRegistrado() {
            UUID id = registrar(e4());
            cambiarEstado(id, "ALTA").expectStatus().isOk().expectBody().jsonPath("$.estado").isEqualTo("ALTA");
        }

        @Test
        void transicionInvalidaResponde409SinAuditar() {
            UUID id = registrar(e4());
            cambiarEstado(id, "ALTA").expectStatus().isOk();

            cambiarEstado(id, "EN_CONSULTA").expectStatus().isEqualTo(HttpStatus.CONFLICT)
                    .expectBody()
                    .jsonPath("$.title").isEqualTo("Transición de estado inválida")
                    .jsonPath("$.detail").value(d -> assertThat(d.toString())
                            .contains("No se puede pasar de ALTA a EN_CONSULTA"));

            client.get().uri("/triage/pacientes/{id}/auditoria", id).exchange()
                    .expectBody().jsonPath("$.length()").isEqualTo(2);
        }

        @Test
        void estadoDesconocidoEs400() {
            UUID id = registrar(e4());
            cambiarEstado(id, "DORMIDO").expectStatus().isBadRequest()
                    .expectBody().jsonPath("$.errores[0].campo").isEqualTo("estado");
        }

        @Test
        void pacienteInexistenteEs404() {
            cambiarEstado(UUID.randomUUID(), "ALTA").expectStatus().isNotFound();
            client.get().uri("/triage/pacientes/{id}", UUID.randomUUID()).exchange().expectStatus().isNotFound();
        }

        @Test
        void idMalFormadoEs400() {
            client.get().uri("/triage/pacientes/no-es-uuid").exchange().expectStatus().isBadRequest();
        }

        @Test
        void consultaDevuelveDatosCompletosFlagsYTiempoEnEstado() {
            UUID id = registrar(cuerpo(130, 180, 110, 97, 36.8, 8, 15, "Dolor torácico"));
            client.get().uri("/triage/pacientes/{id}", id).exchange()
                    .expectStatus().isOk()
                    .expectBody()
                    .jsonPath("$.id").isEqualTo(id.toString())
                    .jsonPath("$.nombreCompleto").isEqualTo("Paciente de Prueba")
                    .jsonPath("$.signosVitales.frecuenciaCardiaca").isEqualTo(130)
                    .jsonPath("$.signosVitales.temperatura").isEqualTo(36.8)
                    .jsonPath("$.nivel").isEqualTo("CRITICO")
                    .jsonPath("$.estado").isEqualTo("REGISTRADO")
                    .jsonPath("$.flags.escalado").isEqualTo(false)
                    .jsonPath("$.tiempoEnEstadoActualMinutos").isNumber();
        }

        @Test
        void laAuditoriaNoSePuedeBorrarNiModificarNiSiquieraDesdeLaBaseDeDatos() {
            UUID id = registrar(e4());

            StepVerifier.create(db.sql("DELETE FROM auditoria_clinica WHERE paciente_id = :id").bind("id", id)
                            .fetch().rowsUpdated())
                    .expectErrorSatisfies(e -> assertThat(e).hasMessageContaining("inmutable"))
                    .verify();
            StepVerifier.create(db.sql("UPDATE auditoria_clinica SET tipo_evento = 'ALTA' WHERE paciente_id = :id")
                            .bind("id", id).fetch().rowsUpdated())
                    .expectErrorSatisfies(e -> assertThat(e).hasMessageContaining("inmutable"))
                    .verify();
        }
    }
}
