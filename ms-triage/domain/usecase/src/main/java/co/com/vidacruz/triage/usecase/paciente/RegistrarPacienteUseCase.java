package co.com.vidacruz.triage.usecase.paciente;

import co.com.vidacruz.triage.model.auditoria.EntradaAuditoria;
import co.com.vidacruz.triage.model.evento.EventoTriaje;
import co.com.vidacruz.triage.model.gateways.AuditoriaRepository;
import co.com.vidacruz.triage.model.gateways.BandejaEventos;
import co.com.vidacruz.triage.model.gateways.MetricasTriaje;
import co.com.vidacruz.triage.model.gateways.PacienteRepository;
import co.com.vidacruz.triage.model.gateways.UnidadDeTrabajo;
import co.com.vidacruz.triage.model.paciente.EstadoClinico;
import co.com.vidacruz.triage.model.paciente.NivelTriaje;
import co.com.vidacruz.triage.model.paciente.NuevoPaciente;
import co.com.vidacruz.triage.model.paciente.Paciente;
import co.com.vidacruz.triage.model.triaje.ClasificadorTriaje;
import co.com.vidacruz.triage.model.triaje.PoliticaSla;
import lombok.RequiredArgsConstructor;
import reactor.core.publisher.Mono;

import java.time.Clock;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.UUID;

/**
 * RF-01: valida, clasifica (RN-01), asigna SLA (RN-02) y registra al paciente.
 * Paciente, auditoría (RN-04) y evento {@code paciente_registrado} se guardan en una sola transacción.
 */
@RequiredArgsConstructor
public class RegistrarPacienteUseCase {

    private final PacienteRepository pacientes;
    private final AuditoriaRepository auditoria;
    private final BandejaEventos bandejaEventos;
    private final UnidadDeTrabajo unidadDeTrabajo;
    private final ClasificadorTriaje clasificador;
    private final PoliticaSla politicaSla;
    private final MetricasTriaje metricas;
    private final Clock reloj;

    public Mono<Paciente> ejecutar(NuevoPaciente nuevo) {
        return Mono.fromSupplier(() -> construir(nuevo))
                .flatMap(paciente -> unidadDeTrabajo.enTransaccion(
                        pacientes.guardar(paciente)
                                .flatMap(guardado -> auditoria.registrar(EntradaAuditoria.registro(guardado))
                                        .then(Mono.defer(() -> bandejaEventos.encolar(EventoTriaje.registrado(guardado))))
                                        .thenReturn(guardado))))
                .doOnNext(p -> metricas.pacienteClasificado(p.nivel()));
    }

    private Paciente construir(NuevoPaciente nuevo) {
        nuevo.validar();
        NivelTriaje nivel = clasificador.clasificar(nuevo.signosVitales(), nuevo.quejaPrincipal());
        Instant ahora = reloj.instant().truncatedTo(ChronoUnit.MICROS);
        return Paciente.builder()
                .id(UUID.randomUUID())
                .nombreCompleto(nuevo.nombreCompleto().trim())
                .edad(nuevo.edad())
                .signosVitales(nuevo.signosVitales())
                .quejaPrincipal(nuevo.quejaPrincipal().trim())
                .nivel(nivel)
                .slaMinutos(politicaSla.slaMinutos(nivel))
                .estado(EstadoClinico.REGISTRADO)
                .fechaRegistro(ahora)
                .fechaCambioEstado(ahora)
                .escalado(false)
                .build();
    }
}
