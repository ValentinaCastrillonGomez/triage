package co.com.vidacruz.triage.usecase.sla;

import co.com.vidacruz.triage.model.auditoria.EntradaAuditoria;
import co.com.vidacruz.triage.model.auditoria.TipoEventoClinico;
import co.com.vidacruz.triage.model.evento.EventoTriaje;
import co.com.vidacruz.triage.model.evento.TipoEventoTriaje;
import co.com.vidacruz.triage.model.gateways.AuditoriaRepository;
import co.com.vidacruz.triage.model.gateways.BandejaEventos;
import co.com.vidacruz.triage.model.gateways.MetricasTriaje;
import co.com.vidacruz.triage.model.gateways.PacienteRepository;
import co.com.vidacruz.triage.model.gateways.UnidadDeTrabajo;
import co.com.vidacruz.triage.model.paciente.EstadoClinico;
import co.com.vidacruz.triage.model.paciente.NivelTriaje;
import co.com.vidacruz.triage.model.paciente.Paciente;
import co.com.vidacruz.triage.model.triaje.PoliticaSla;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;
import reactor.test.StepVerifier;

import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.Map;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.anyDouble;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class EscalarPacientesVencidosUseCaseTest {

    private static final Instant AHORA = Instant.parse("2026-12-20T14:10:00Z");

    @Mock PacienteRepository pacientes;
    @Mock AuditoriaRepository auditoria;
    @Mock BandejaEventos bandeja;
    @Mock UnidadDeTrabajo unidadDeTrabajo;
    @Mock MetricasTriaje metricas;

    private EscalarPacientesVencidosUseCase useCase;

    @BeforeEach
    void setUp() {
        useCase = new EscalarPacientesVencidosUseCase(pacientes, auditoria, bandeja, unidadDeTrabajo,
                new PoliticaSla(Map.of(), 0.1), metricas, Clock.fixed(AHORA, ZoneOffset.UTC));
        when(unidadDeTrabajo.enTransaccion(any())).thenAnswer(inv -> inv.getArgument(0));
    }

    private static Paciente escalado(NivelTriaje nivel, int sla, long minutosEspera) {
        return Paciente.builder().id(UUID.randomUUID()).nivel(nivel).slaMinutos(sla)
                .estado(EstadoClinico.REGISTRADO).escalado(true)
                .fechaRegistro(AHORA.minusSeconds(minutosEspera * 60)).fechaEscalamiento(AHORA)
                .fechaCambioEstado(AHORA.minusSeconds(minutosEspera * 60)).build();
    }

    @Test
    void auditaPublicaYMideCadaPacienteEscalado() {
        Paciente critico = escalado(NivelTriaje.CRITICO, 5, 6);
        Paciente urgente = escalado(NivelTriaje.URGENTE, 10, 12);
        when(pacientes.escalarVencidos(AHORA, 0.1, 50)).thenReturn(Flux.just(critico, urgente));
        when(auditoria.registrar(any())).thenAnswer(inv -> Mono.just(inv.getArgument(0)));
        when(bandeja.encolar(any())).thenReturn(Mono.empty());

        StepVerifier.create(useCase.ejecutar(50))
                .assertNext(lista -> assertThat(lista).containsExactly(critico, urgente))
                .verifyComplete();

        ArgumentCaptor<EntradaAuditoria> aud = ArgumentCaptor.forClass(EntradaAuditoria.class);
        verify(auditoria, times(2)).registrar(aud.capture());
        assertThat(aud.getAllValues()).allSatisfy(a -> {
            assertThat(a.tipoEvento()).isEqualTo(TipoEventoClinico.ESCALAMIENTO);
            assertThat(a.estadoAnterior()).isEqualTo(EstadoClinico.REGISTRADO);
            assertThat(a.estadoNuevo()).isEqualTo(EstadoClinico.REGISTRADO);
            assertThat(a.timestamp()).isEqualTo(AHORA);
        });

        ArgumentCaptor<EventoTriaje> ev = ArgumentCaptor.forClass(EventoTriaje.class);
        verify(bandeja, times(2)).encolar(ev.capture());
        assertThat(ev.getAllValues()).extracting(EventoTriaje::tipo).containsOnly(TipoEventoTriaje.PACIENTE_ESCALADO);
        assertThat(ev.getAllValues().getFirst().data())
                .containsEntry("nivel", "CRITICO")
                .containsEntry("slaMinutos", 5)
                .containsEntry("minutosEsperando", 6.0);

        verify(metricas).pacienteEscalado(NivelTriaje.CRITICO);
        verify(metricas).pacienteEscalado(NivelTriaje.URGENTE);
    }

    @Test
    void sinPacientesVencidosNoAuditaNiPublica() {
        when(pacientes.escalarVencidos(any(), anyDouble(), anyInt())).thenReturn(Flux.empty());

        StepVerifier.create(useCase.ejecutar(50))
                .assertNext(lista -> assertThat(lista).isEmpty())
                .verifyComplete();

        verify(auditoria, never()).registrar(any());
        verify(bandeja, never()).encolar(any());
        verify(metricas, never()).pacienteEscalado(any());
    }

    @Test
    void siFallaLaAuditoriaNoSeRegistranMetricas() {
        when(pacientes.escalarVencidos(any(), anyDouble(), anyInt()))
                .thenReturn(Flux.just(escalado(NivelTriaje.CRITICO, 5, 6)));
        when(auditoria.registrar(any())).thenReturn(Mono.error(new IllegalStateException("bd")));

        StepVerifier.create(useCase.ejecutar(50)).expectError(IllegalStateException.class).verify();
        verify(metricas, never()).pacienteEscalado(any());
        verify(bandeja, never()).encolar(any());
    }
}
