package co.com.vidacruz.triage.usecase.paciente;

import co.com.vidacruz.triage.model.auditoria.EntradaAuditoria;
import co.com.vidacruz.triage.model.auditoria.TipoEventoClinico;
import co.com.vidacruz.triage.model.evento.EventoTriaje;
import co.com.vidacruz.triage.model.evento.TipoEventoTriaje;
import co.com.vidacruz.triage.model.exceptions.DatosInvalidosException;
import co.com.vidacruz.triage.model.gateways.AuditoriaRepository;
import co.com.vidacruz.triage.model.gateways.BandejaEventos;
import co.com.vidacruz.triage.model.gateways.MetricasTriaje;
import co.com.vidacruz.triage.model.gateways.PacienteRepository;
import co.com.vidacruz.triage.model.gateways.UnidadDeTrabajo;
import co.com.vidacruz.triage.model.paciente.EstadoClinico;
import co.com.vidacruz.triage.model.paciente.NivelTriaje;
import co.com.vidacruz.triage.model.paciente.NuevoPaciente;
import co.com.vidacruz.triage.model.paciente.Paciente;
import co.com.vidacruz.triage.model.paciente.SignosVitales;
import co.com.vidacruz.triage.model.triaje.ClasificadorTriaje;
import co.com.vidacruz.triage.model.triaje.PoliticaSla;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import reactor.core.publisher.Mono;
import reactor.test.StepVerifier;

import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class RegistrarPacienteUseCaseTest {

    private static final Instant AHORA = Instant.parse("2026-12-20T14:00:00Z");

    @Mock PacienteRepository pacientes;
    @Mock AuditoriaRepository auditoria;
    @Mock BandejaEventos bandeja;
    @Mock UnidadDeTrabajo unidadDeTrabajo;
    @Mock MetricasTriaje metricas;

    private RegistrarPacienteUseCase useCase;

    @BeforeEach
    void setUp() {
        useCase = new RegistrarPacienteUseCase(pacientes, auditoria, bandeja, unidadDeTrabajo,
                new ClasificadorTriaje(List.of("renovación de recetario")), PoliticaSla.porDefecto(), metricas,
                Clock.fixed(AHORA, ZoneOffset.UTC));
    }

    private static NuevoPaciente e1() {
        return NuevoPaciente.builder().nombreCompleto("  Juan Pérez ").edad(54).quejaPrincipal("Dolor torácico")
                .signosVitales(new SignosVitales(130, 180, 110, 97, 36.8, 8, 15)).build();
    }

    @Test
    void registraClasificaYGuardaPacienteAuditoriaYEventoEnUnaTransaccion() {
        when(unidadDeTrabajo.enTransaccion(any())).thenAnswer(inv -> inv.getArgument(0));
        when(pacientes.guardar(any())).thenAnswer(inv -> Mono.just(inv.getArgument(0)));
        when(auditoria.registrar(any())).thenAnswer(inv -> Mono.just(inv.getArgument(0)));
        when(bandeja.encolar(any())).thenReturn(Mono.empty());

        StepVerifier.create(useCase.ejecutar(e1()))
                .assertNext(p -> {
                    assertThat(p.id()).isNotNull();
                    assertThat(p.nombreCompleto()).isEqualTo("Juan Pérez");
                    assertThat(p.nivel()).isEqualTo(NivelTriaje.CRITICO);
                    assertThat(p.slaMinutos()).isEqualTo(5);
                    assertThat(p.estado()).isEqualTo(EstadoClinico.REGISTRADO);
                    assertThat(p.fechaRegistro()).isEqualTo(AHORA);
                    assertThat(p.escalado()).isFalse();
                })
                .verifyComplete();

        ArgumentCaptor<EntradaAuditoria> aud = ArgumentCaptor.forClass(EntradaAuditoria.class);
        verify(auditoria).registrar(aud.capture());
        assertThat(aud.getValue().tipoEvento()).isEqualTo(TipoEventoClinico.REGISTRO);
        assertThat(aud.getValue().estadoAnterior()).isNull();
        assertThat(aud.getValue().estadoNuevo()).isEqualTo(EstadoClinico.REGISTRADO);

        ArgumentCaptor<EventoTriaje> evento = ArgumentCaptor.forClass(EventoTriaje.class);
        verify(bandeja).encolar(evento.capture());
        assertThat(evento.getValue().tipo()).isEqualTo(TipoEventoTriaje.PACIENTE_REGISTRADO);
        assertThat(evento.getValue().data()).containsEntry("nivel", "CRITICO").containsEntry("slaMinutos", 5);
        verify(unidadDeTrabajo).enTransaccion(any());
        verify(metricas).pacienteClasificado(NivelTriaje.CRITICO);
    }

    @Test
    void datosInvalidosNoTocanLaPersistencia() {
        NuevoPaciente invalido = e1().toBuilder().signosVitales(new SignosVitales(300, 180, 110, 97, 36.8, 8, 15))
                .build();

        StepVerifier.create(useCase.ejecutar(invalido))
                .expectErrorSatisfies(e -> assertThat(e).isInstanceOf(DatosInvalidosException.class)
                        .hasMessageContaining("frecuenciaCardiaca"))
                .verify();

        verify(pacientes, never()).guardar(any());
        verify(bandeja, never()).encolar(any());
        verify(metricas, never()).pacienteClasificado(any());
    }

    @Test
    void siFallaLaAuditoriaElErrorSePropagaParaQueLaTransaccionHagaRollback() {
        when(unidadDeTrabajo.enTransaccion(any())).thenAnswer(inv -> inv.getArgument(0));
        when(pacientes.guardar(any())).thenAnswer(inv -> Mono.just(inv.<Paciente>getArgument(0)));
        when(auditoria.registrar(any())).thenReturn(Mono.error(new IllegalStateException("bd caída")));

        StepVerifier.create(useCase.ejecutar(e1())).expectError(IllegalStateException.class).verify();
        verify(bandeja, never()).encolar(any());
    }
}
