package co.com.vidacruz.triage.usecase.paciente;

import co.com.vidacruz.triage.model.auditoria.EntradaAuditoria;
import co.com.vidacruz.triage.model.auditoria.TipoEventoClinico;
import co.com.vidacruz.triage.model.evento.EventoTriaje;
import co.com.vidacruz.triage.model.evento.TipoEventoTriaje;
import co.com.vidacruz.triage.model.exceptions.PacienteNoEncontradoException;
import co.com.vidacruz.triage.model.exceptions.TransicionInvalidaException;
import co.com.vidacruz.triage.model.gateways.AuditoriaRepository;
import co.com.vidacruz.triage.model.gateways.BandejaEventos;
import co.com.vidacruz.triage.model.gateways.MetricasTriaje;
import co.com.vidacruz.triage.model.gateways.PacienteRepository;
import co.com.vidacruz.triage.model.gateways.UnidadDeTrabajo;
import co.com.vidacruz.triage.model.paciente.EstadoClinico;
import co.com.vidacruz.triage.model.paciente.NivelTriaje;
import co.com.vidacruz.triage.model.paciente.Paciente;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import reactor.core.publisher.Mono;
import reactor.test.StepVerifier;

import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class CambiarEstadoUseCaseTest {

    private static final Instant AHORA = Instant.parse("2026-12-20T14:10:00Z");
    private static final UUID ID = UUID.randomUUID();

    @Mock PacienteRepository pacientes;
    @Mock AuditoriaRepository auditoria;
    @Mock BandejaEventos bandeja;
    @Mock UnidadDeTrabajo unidadDeTrabajo;
    @Mock MetricasTriaje metricas;

    private CambiarEstadoUseCase useCase;

    @BeforeEach
    void setUp() {
        useCase = new CambiarEstadoUseCase(pacientes, auditoria, bandeja, unidadDeTrabajo, metricas,
                Clock.fixed(AHORA, ZoneOffset.UTC));
    }

    private static Paciente enEstado(EstadoClinico estado) {
        return Paciente.builder().id(ID).nivel(NivelTriaje.URGENTE).slaMinutos(10).estado(estado)
                .fechaRegistro(AHORA.minusSeconds(600)).fechaCambioEstado(AHORA.minusSeconds(600)).build();
    }

    private void persistenciaExitosa() {
        when(unidadDeTrabajo.enTransaccion(any())).thenAnswer(inv -> inv.getArgument(0));
        when(pacientes.cambiarEstado(eq(ID), any(), any(), eq(AHORA))).thenAnswer(inv ->
                Mono.just(enEstado(inv.getArgument(2)).toBuilder().fechaCambioEstado(AHORA).build()));
        when(auditoria.registrar(any())).thenAnswer(inv -> Mono.just(inv.getArgument(0)));
        when(bandeja.encolar(any())).thenReturn(Mono.empty());
    }

    @ParameterizedTest(name = "{0} -> {1} publica {2} y audita {3}")
    @CsvSource({
            "REGISTRADO,EN_CONSULTA,PACIENTE_EN_CONSULTA,ENTRADA_CONSULTA",
            "REGISTRADO,ALTA,PACIENTE_ALTA,ALTA",
            "EN_CONSULTA,ALTA,PACIENTE_ALTA,ALTA"})
    void transicionesValidas(EstadoClinico desde, EstadoClinico hacia, TipoEventoTriaje evento,
                             TipoEventoClinico tipoAuditoria) {
        when(pacientes.buscarPorId(ID)).thenReturn(Mono.just(enEstado(desde)));
        persistenciaExitosa();

        StepVerifier.create(useCase.ejecutar(ID, hacia))
                .assertNext(p -> assertThat(p.estado()).isEqualTo(hacia))
                .verifyComplete();

        verify(pacientes).cambiarEstado(ID, desde, hacia, AHORA);
        ArgumentCaptor<EntradaAuditoria> aud = ArgumentCaptor.forClass(EntradaAuditoria.class);
        verify(auditoria).registrar(aud.capture());
        assertThat(aud.getValue()).extracting(EntradaAuditoria::estadoAnterior, EntradaAuditoria::estadoNuevo,
                EntradaAuditoria::tipoEvento, EntradaAuditoria::timestamp).containsExactly(desde, hacia, tipoAuditoria, AHORA);
        ArgumentCaptor<EventoTriaje> ev = ArgumentCaptor.forClass(EventoTriaje.class);
        verify(bandeja).encolar(ev.capture());
        assertThat(ev.getValue().tipo()).isEqualTo(evento);
        assertThat(ev.getValue().data()).containsEntry("estadoAnterior", desde.name())
                .containsEntry("estado", hacia.name()).containsEntry("nivel", "URGENTE");
    }

    @ParameterizedTest(name = "{0} -> {1} es inválida")
    @CsvSource({"ALTA,EN_CONSULTA", "ALTA,REGISTRADO", "EN_CONSULTA,REGISTRADO", "REGISTRADO,REGISTRADO",
            "ALTA,ALTA"})
    void transicionesInvalidasNoModificanNada(EstadoClinico desde, EstadoClinico hacia) {
        when(pacientes.buscarPorId(ID)).thenReturn(Mono.just(enEstado(desde)));

        StepVerifier.create(useCase.ejecutar(ID, hacia))
                .expectErrorSatisfies(e -> assertThat(e).isInstanceOf(TransicionInvalidaException.class)
                        .hasMessageContaining("No se puede pasar de " + desde + " a " + hacia))
                .verify();

        verify(pacientes, never()).cambiarEstado(any(), any(), any(), any());
        verify(auditoria, never()).registrar(any());
        verify(bandeja, never()).encolar(any());
    }

    @Test
    void pacienteInexistente() {
        when(pacientes.buscarPorId(ID)).thenReturn(Mono.empty());
        StepVerifier.create(useCase.ejecutar(ID, EstadoClinico.ALTA))
                .expectError(PacienteNoEncontradoException.class).verify();
    }

    @Test
    void cambioConcurrenteDetectadoPorLaActualizacionCondicional() {
        when(pacientes.buscarPorId(ID)).thenReturn(Mono.just(enEstado(EstadoClinico.REGISTRADO)));
        when(unidadDeTrabajo.enTransaccion(any())).thenAnswer(inv -> inv.getArgument(0));
        when(pacientes.cambiarEstado(any(), any(), any(), any())).thenReturn(Mono.empty());

        StepVerifier.create(useCase.ejecutar(ID, EstadoClinico.EN_CONSULTA))
                .expectErrorSatisfies(e -> assertThat(e).isInstanceOf(TransicionInvalidaException.class)
                        .hasMessageContaining("cambió"))
                .verify();
        verify(auditoria, never()).registrar(any());
        verify(bandeja, never()).encolar(any());
    }
}
