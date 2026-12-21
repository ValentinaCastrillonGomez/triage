package co.com.vidacruz.asistente;

import co.com.vidacruz.asistente.ModelosFalsos.ChatFalso;
import io.github.resilience4j.circuitbreaker.CircuitBreaker;
import io.github.resilience4j.circuitbreaker.CircuitBreakerRegistry;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.test.web.reactive.server.WebTestClient;

import java.time.Duration;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.awaitility.Awaitility.await;

@DisplayName("RF-04 A / RN-05 consulta con RAG, citas, anti-alucinación y modo degradado")
class ConsultaRagIT extends IntegracionBase {

    static final String AVISO = "No existe un protocolo disponible en el corpus oficial para responder esta pregunta.";

    @Autowired
    WebTestClient client;

    @Autowired
    ChatFalso chat;

    @Autowired
    CircuitBreakerRegistry circuitBreakers;

    @BeforeEach
    void corpusListo() {
        await().atMost(Duration.ofSeconds(20)).untilAsserted(() ->
                client.get().uri("/actuator/health/readiness").exchange().expectStatus().isOk());
    }

    @AfterEach
    void restaurar() {
        chat.modo(ChatFalso.Modo.RESPONDER_CITANDO_F1);
        circuitBreakers.circuitBreaker("llm").reset();
    }

    private WebTestClient.ResponseSpec consultar(String pregunta) {
        return client.post().uri("/asistente/consulta").bodyValue(Map.of("pregunta", pregunta)).exchange();
    }

    @Test
    void consulta1CrisisHipertensivaRespondeConPROTO001() {
        consultar("¿Cuáles son las medidas iniciales ante una crisis hipertensiva?")
                .expectStatus().isOk()
                .expectBody()
                .jsonPath("$.respuesta").value(r -> assertThat(r.toString()).contains("Reconfirmar la presión"))
                .jsonPath("$.fuentes.length()").isEqualTo(1)
                .jsonPath("$.fuentes[0].protocolo").isEqualTo("PROTO-001")
                .jsonPath("$.fuentes[0].seccion").isEqualTo("Medidas iniciales");
    }

    @Test
    void consulta2AntibioticoEnSepsisRespondeConPROTO002() {
        consultar("¿Cuándo se administra el primer antibiótico en sepsis?")
                .expectStatus().isOk()
                .expectBody()
                .jsonPath("$.respuesta").value(r -> assertThat(r.toString()).contains("antibiótico"))
                .jsonPath("$.fuentes[0].protocolo").isEqualTo("PROTO-002")
                .jsonPath("$.fuentes[0].seccion").isEqualTo("Acciones iniciales");
    }

    @Test
    void consulta3DiabetesSinProtocoloNoGeneraContenidoNiInvocaAlModelo() {
        int llamadasAntes = chat.llamadas();

        consultar("¿Cuál es el tratamiento de primera línea para la diabetes tipo 2?")
                .expectStatus().isOk()
                .expectBody()
                .jsonPath("$.respuesta").isEqualTo(AVISO)
                .jsonPath("$.fuentes.length()").isEqualTo(0);

        assertThat(chat.llamadas()).as("el modelo no debe ser invocado").isEqualTo(llamadasAntes);
    }

    @Test
    void siElModeloInventaUnaFuenteSeDevuelveSoloElAviso() {
        chat.modo(ChatFalso.Modo.CITAR_FUENTE_INEXISTENTE);
        consultar("¿Cuáles son las medidas iniciales ante una crisis hipertensiva?")
                .expectStatus().isOk()
                .expectBody()
                .jsonPath("$.respuesta").isEqualTo(AVISO)
                .jsonPath("$.fuentes.length()").isEqualTo(0);
    }

    @Test
    void siElModeloIndicaSinCoincidenciaSeDevuelveElAviso() {
        chat.modo(ChatFalso.Modo.SIN_COINCIDENCIA);
        consultar("¿Cuáles son las contraindicaciones en crisis hipertensiva?")
                .expectStatus().isOk()
                .expectBody().jsonPath("$.respuesta").isEqualTo(AVISO);
    }

    @Test
    void proveedorCaidoResponde503YAbreElCircuitoSinAfectarElRestoDelServicio() {
        chat.modo(ChatFalso.Modo.FALLAR);

        consultar("¿Cuáles son las medidas iniciales ante una crisis hipertensiva?")
                .expectStatus().isEqualTo(HttpStatus.SERVICE_UNAVAILABLE)
                .expectHeader().valueEquals("Retry-After", "30")
                .expectHeader().contentType(MediaType.APPLICATION_PROBLEM_JSON)
                .expectBody()
                .jsonPath("$.title").isEqualTo("Asistente en modo degradado")
                .jsonPath("$.detail").value(d -> assertThat(d.toString()).contains("no está disponible"));

        for (int i = 0; i < 4; i++) {
            consultar("¿Cuáles son las medidas iniciales ante una crisis hipertensiva?")
                    .expectStatus().isEqualTo(HttpStatus.SERVICE_UNAVAILABLE);
        }
        assertThat(circuitBreakers.circuitBreaker("llm").getState()).isEqualTo(CircuitBreaker.State.OPEN);

        // Con el circuito abierto, el modelo ya no se invoca
        int llamadas = chat.llamadas();
        consultar("¿Cuáles son las medidas iniciales ante una crisis hipertensiva?")
                .expectStatus().isEqualTo(HttpStatus.SERVICE_UNAVAILABLE);
        assertThat(chat.llamadas()).isEqualTo(llamadas);

        // El resto del servicio sigue operando
        client.get().uri("/asistente/estado-urgencias").exchange().expectStatus().isOk();
        client.get().uri("/actuator/health/readiness").exchange().expectStatus().isOk();
    }

    @Test
    void preguntaVaciaOMuyCortaEs400() {
        consultar("hola").expectStatus().isBadRequest()
                .expectBody().jsonPath("$.errores[0].campo").isEqualTo("pregunta");
        client.post().uri("/asistente/consulta").bodyValue(Map.of()).exchange().expectStatus().isBadRequest();
    }
}
