package co.com.vidacruz.asistente.usecase.consulta;

import co.com.vidacruz.asistente.model.consulta.BorradorRespuesta;
import co.com.vidacruz.asistente.model.consulta.Fuente;
import co.com.vidacruz.asistente.model.consulta.ReferenciaContexto;
import co.com.vidacruz.asistente.model.consulta.RespuestaAsistente;
import co.com.vidacruz.asistente.model.consulta.ResultadoConsulta;
import co.com.vidacruz.asistente.model.exceptions.AsistenteNoDisponibleException;
import co.com.vidacruz.asistente.model.exceptions.DatosInvalidosException;
import co.com.vidacruz.asistente.model.gateways.MetricasAsistente;
import co.com.vidacruz.asistente.model.gateways.ModeloLenguaje;
import co.com.vidacruz.asistente.model.gateways.RepositorioProtocolos;
import co.com.vidacruz.asistente.model.protocolo.FragmentoProtocolo;
import co.com.vidacruz.asistente.model.protocolo.FragmentoRecuperado;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.NullAndEmptySource;
import org.junit.jupiter.params.provider.ValueSource;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;
import reactor.test.StepVerifier;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyDouble;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class ConsultarProtocolosUseCaseTest {

    private static final String PREGUNTA = "¿Cuáles son las medidas iniciales ante una crisis hipertensiva?";
    private static final FragmentoProtocolo MEDIDAS = new FragmentoProtocolo("PROTO-001#medidas-iniciales",
            "PROTO-001", "Crisis Hipertensiva, manejo inicial", "Medidas iniciales", "Reconfirmar la presión...");
    private static final FragmentoProtocolo DEFINICION = new FragmentoProtocolo("PROTO-001#definicion",
            "PROTO-001", "Crisis Hipertensiva, manejo inicial", "Definición", "Presión mayor o igual a 180/120...");

    @Mock RepositorioProtocolos protocolos;
    @Mock ModeloLenguaje modelo;
    @Mock MetricasAsistente metricas;

    private ConsultarProtocolosUseCase useCase;

    @BeforeEach
    void setUp() {
        useCase = new ConsultarProtocolosUseCase(protocolos, modelo, metricas, 4, 0.7);
    }

    @Test
    void respondeConLasFuentesDeLosFragmentosCitados() {
        when(protocolos.buscar(PREGUNTA, 4, 0.7)).thenReturn(Flux.just(
                new FragmentoRecuperado(MEDIDAS, 0.83), new FragmentoRecuperado(DEFINICION, 0.73)));
        when(modelo.redactar(eq(PREGUNTA), any())).thenReturn(Mono.just(
                new BorradorRespuesta("Reconfirmar la presión tras 5 minutos de reposo.", List.of("F1"), false)));

        StepVerifier.create(useCase.ejecutar("  " + PREGUNTA + " "))
                .assertNext(r -> {
                    assertThat(r.resultado()).isEqualTo(ResultadoConsulta.RESPONDIDA);
                    assertThat(r.fuentes()).containsExactly(new Fuente("PROTO-001", "Medidas iniciales"));
                })
                .verifyComplete();

        @SuppressWarnings("unchecked")
        ArgumentCaptor<List<ReferenciaContexto>> contexto = ArgumentCaptor.forClass(List.class);
        verify(modelo).redactar(eq(PREGUNTA), contexto.capture());
        assertThat(contexto.getValue()).extracting(ReferenciaContexto::etiqueta).containsExactly("F1", "F2");
        verify(metricas).consultaResuelta(ResultadoConsulta.RESPONDIDA);
    }

    @Test
    void sinFragmentosRelevantesDevuelveElAvisoSinInvocarAlModelo() {
        when(protocolos.buscar(anyString(), anyInt(), anyDouble())).thenReturn(Flux.empty());

        StepVerifier.create(useCase.ejecutar("¿Cuál es el tratamiento de primera línea para la diabetes tipo 2?"))
                .expectNext(RespuestaAsistente.sinProtocolo())
                .verifyComplete();

        verify(modelo, never()).redactar(anyString(), any());
        verify(metricas).consultaResuelta(ResultadoConsulta.SIN_PROTOCOLO);
    }

    @Test
    void siElModeloCitaUnaFuenteQueNoSeLeEntregoLaRespuestaSeDescarta() {
        when(protocolos.buscar(anyString(), anyInt(), anyDouble()))
                .thenReturn(Flux.just(new FragmentoRecuperado(MEDIDAS, 0.8)));
        when(modelo.redactar(anyString(), any())).thenReturn(Mono.just(
                new BorradorRespuesta("Administrar labetalol 20 mg IV", List.of("F3"), false)));

        StepVerifier.create(useCase.ejecutar(PREGUNTA))
                .assertNext(r -> {
                    assertThat(r.respuesta()).isEqualTo(RespuestaAsistente.AVISO_SIN_PROTOCOLO);
                    assertThat(r.respuesta()).doesNotContain("labetalol");
                    assertThat(r.fuentes()).isEmpty();
                })
                .verifyComplete();
    }

    @Test
    void siElModeloIndicaQueElContextoNoRespondeSeDevuelveElAviso() {
        when(protocolos.buscar(anyString(), anyInt(), anyDouble()))
                .thenReturn(Flux.just(new FragmentoRecuperado(MEDIDAS, 0.71)));
        when(modelo.redactar(anyString(), any())).thenReturn(Mono.just(BorradorRespuesta.vacia()));

        StepVerifier.create(useCase.ejecutar("¿Qué hacer ante un infarto agudo de miocardio?"))
                .expectNext(RespuestaAsistente.sinProtocolo())
                .verifyComplete();
    }

    @Test
    void proveedorCaidoPropagaElModoDegradadoYLoMide() {
        when(protocolos.buscar(anyString(), anyInt(), anyDouble()))
                .thenReturn(Flux.error(new AsistenteNoDisponibleException("caído")));

        StepVerifier.create(useCase.ejecutar(PREGUNTA)).expectError(AsistenteNoDisponibleException.class).verify();
        verify(metricas).consultaResuelta(ResultadoConsulta.DEGRADADA);
    }

    @ParameterizedTest
    @NullAndEmptySource
    @ValueSource(strings = {"hola", "   "})
    void preguntaInvalida(String pregunta) {
        StepVerifier.create(useCase.ejecutar(pregunta))
                .expectErrorSatisfies(e -> assertThat(e).isInstanceOf(DatosInvalidosException.class)
                        .hasMessageContaining("pregunta"))
                .verify();
        verify(protocolos, never()).buscar(anyString(), anyInt(), anyDouble());
    }

    @Test
    void preguntaDemasiadoLarga() {
        StepVerifier.create(useCase.ejecutar("a".repeat(501)))
                .expectError(DatosInvalidosException.class).verify();
    }
}
