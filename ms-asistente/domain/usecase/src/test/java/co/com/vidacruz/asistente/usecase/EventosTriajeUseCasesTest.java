package co.com.vidacruz.asistente.usecase;

import co.com.vidacruz.asistente.model.alerta.AlertaEscalamiento;
import co.com.vidacruz.asistente.model.evento.EventoTriaje;
import co.com.vidacruz.asistente.model.evento.TipoEventoTriaje;
import co.com.vidacruz.asistente.model.gateways.CanalAlertas;
import co.com.vidacruz.asistente.model.gateways.MetricasAsistente;
import co.com.vidacruz.asistente.model.gateways.NotificadorExterno;
import co.com.vidacruz.asistente.model.gateways.RegistroAlertas;
import co.com.vidacruz.asistente.model.gateways.VistaUrgencias;
import co.com.vidacruz.asistente.model.urgencias.NivelTriaje;
import co.com.vidacruz.asistente.usecase.alertas.NotificarEscalamientoUseCase;
import co.com.vidacruz.asistente.usecase.urgencias.ActualizarVistaUrgenciasUseCase;
import co.com.vidacruz.asistente.usecase.urgencias.ConsultarEstadoUrgenciasUseCase;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import reactor.core.publisher.Mono;
import reactor.test.StepVerifier;

import java.time.Instant;
import java.util.Map;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class EventosTriajeUseCasesTest {

    private static final Instant T = Instant.parse("2026-12-20T14:10:00Z");
    private static final UUID PACIENTE = UUID.randomUUID();

    private static EventoTriaje evento(TipoEventoTriaje tipo) {
        return new EventoTriaje(UUID.randomUUID(), tipo, PACIENTE, T, NivelTriaje.CRITICO,
                Map.of("slaMinutos", 5, "minutosEsperando", 6.2, "fechaEscalamiento", T.toString()));
    }

    @Nested
    class VistaDeUrgencias {

        @Mock VistaUrgencias vista;

        @ParameterizedTest
        @EnumSource(value = TipoEventoTriaje.class, names = "PACIENTE_ALTA", mode = EnumSource.Mode.EXCLUDE)
        void losEventosDistintosDelAltaMarcanAlPacienteComoActivo(TipoEventoTriaje tipo) {
            when(vista.marcarActivo(PACIENTE, NivelTriaje.CRITICO)).thenReturn(Mono.empty());
            when(vista.registrarActualizacion(T)).thenReturn(Mono.empty());

            StepVerifier.create(new ActualizarVistaUrgenciasUseCase(vista).procesar(evento(tipo))).verifyComplete();
            verify(vista, never()).marcarAlta(any());
        }

        @Test
        void elAltaRetiraAlPaciente() {
            when(vista.marcarAlta(PACIENTE)).thenReturn(Mono.empty());
            when(vista.registrarActualizacion(T)).thenReturn(Mono.empty());

            StepVerifier.create(new ActualizarVistaUrgenciasUseCase(vista).procesar(evento(TipoEventoTriaje.PACIENTE_ALTA)))
                    .verifyComplete();
            verify(vista, never()).marcarActivo(any(), any());
        }

        @Test
        void elEstadoIncluyeTodosLosNivelesYElTotal() {
            when(vista.contarActivos()).thenReturn(Mono.just(Map.of(NivelTriaje.CRITICO, 2L, NivelTriaje.URGENTE, 1L)));
            when(vista.ultimaActualizacion()).thenReturn(Mono.empty());

            StepVerifier.create(new ConsultarEstadoUrgenciasUseCase(vista).ejecutar())
                    .assertNext(e -> {
                        assertThat(e.activosPorNivel()).hasSize(5).containsEntry(NivelTriaje.CRITICO, 2L)
                                .containsEntry(NivelTriaje.NO_URGENTE_2, 0L);
                        assertThat(e.totalActivos()).isEqualTo(3);
                        assertThat(e.actualizadoEn()).isNull();
                    })
                    .verifyComplete();
        }
    }

    @Nested
    class Alertas {

        @Mock RegistroAlertas registro;
        @Mock CanalAlertas canal;
        @Mock NotificadorExterno externo;
        @Mock MetricasAsistente metricas;

        private NotificarEscalamientoUseCase useCase() {
            return new NotificarEscalamientoUseCase(registro, canal, externo, metricas);
        }

        @Test
        void escalamientoNuevoSePublicaSeNotificaYSeRegistra() {
            EventoTriaje e = evento(TipoEventoTriaje.PACIENTE_ESCALADO);
            when(registro.yaNotificada(e.eventId())).thenReturn(Mono.just(false));
            when(externo.notificar(any())).thenReturn(Mono.empty());
            when(registro.registrar(any())).thenReturn(Mono.empty());

            StepVerifier.create(useCase().procesar(e)).verifyComplete();

            ArgumentCaptor<AlertaEscalamiento> alerta = ArgumentCaptor.forClass(AlertaEscalamiento.class);
            verify(canal).publicar(alerta.capture());
            assertThat(alerta.getValue().nivel()).isEqualTo(NivelTriaje.CRITICO);
            assertThat(alerta.getValue().slaMinutos()).isEqualTo(5);
            assertThat(alerta.getValue().mensaje()).contains("CRITICO").contains("6.2 min").contains("SLA 5 min")
                    .contains(PACIENTE.toString());
            verify(registro).registrar(alerta.getValue());
            verify(metricas).alertaEmitida(NivelTriaje.CRITICO);
        }

        @Test
        void unEventoDuplicadoNoGeneraOtraAlerta() {
            EventoTriaje e = evento(TipoEventoTriaje.PACIENTE_ESCALADO);
            when(registro.yaNotificada(e.eventId())).thenReturn(Mono.just(true));

            StepVerifier.create(useCase().procesar(e)).verifyComplete();
            verify(canal, never()).publicar(any());
            verify(externo, never()).notificar(any());
        }

        @Test
        void unaFallaDelWebhookNoImpideLaAlertaEnTiempoRealNiElRegistro() {
            EventoTriaje e = evento(TipoEventoTriaje.PACIENTE_ESCALADO);
            when(registro.yaNotificada(e.eventId())).thenReturn(Mono.just(false));
            when(externo.notificar(any())).thenReturn(Mono.error(new RuntimeException("webhook caído")));
            when(registro.registrar(any())).thenReturn(Mono.empty());

            StepVerifier.create(useCase().procesar(e)).verifyComplete();
            verify(canal).publicar(any());
            verify(registro).registrar(any());
        }

        @ParameterizedTest
        @EnumSource(value = TipoEventoTriaje.class, names = "PACIENTE_ESCALADO", mode = EnumSource.Mode.EXCLUDE)
        void otrosEventosNoGeneranAlertas(TipoEventoTriaje tipo) {
            StepVerifier.create(useCase().procesar(evento(tipo))).verifyComplete();
            verify(registro, never()).yaNotificada(any());
        }
    }
}
