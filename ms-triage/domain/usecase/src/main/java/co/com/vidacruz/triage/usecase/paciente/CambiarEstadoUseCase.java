package co.com.vidacruz.triage.usecase.paciente;

import co.com.vidacruz.triage.model.auditoria.EntradaAuditoria;
import co.com.vidacruz.triage.model.evento.EventoTriaje;
import co.com.vidacruz.triage.model.exceptions.PacienteNoEncontradoException;
import co.com.vidacruz.triage.model.exceptions.TransicionInvalidaException;
import co.com.vidacruz.triage.model.gateways.AuditoriaRepository;
import co.com.vidacruz.triage.model.gateways.BandejaEventos;
import co.com.vidacruz.triage.model.gateways.MetricasTriaje;
import co.com.vidacruz.triage.model.gateways.PacienteRepository;
import co.com.vidacruz.triage.model.gateways.UnidadDeTrabajo;
import co.com.vidacruz.triage.model.paciente.EstadoClinico;
import co.com.vidacruz.triage.model.paciente.Paciente;
import lombok.RequiredArgsConstructor;
import reactor.core.publisher.Mono;

import java.time.Clock;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.UUID;

/**
 * RF-02: aplica una transición de estado válida, registra auditoría y encola el evento correspondiente.
 * La actualización es condicional sobre el estado leído, lo que evita carreras entre solicitudes concurrentes.
 */
@RequiredArgsConstructor
public class CambiarEstadoUseCase {

    private final PacienteRepository pacientes;
    private final AuditoriaRepository auditoria;
    private final BandejaEventos bandejaEventos;
    private final UnidadDeTrabajo unidadDeTrabajo;
    private final MetricasTriaje metricas;
    private final Clock reloj;

    public Mono<Paciente> ejecutar(UUID pacienteId, EstadoClinico destino) {
        return pacientes.buscarPorId(pacienteId)
                .switchIfEmpty(Mono.error(() -> new PacienteNoEncontradoException(pacienteId)))
                .flatMap(actual -> transicionar(actual, destino));
    }

    private Mono<Paciente> transicionar(Paciente actual, EstadoClinico destino) {
        EstadoClinico anterior = actual.estado();
        if (!anterior.puedeTransicionarA(destino)) {
            return Mono.error(new TransicionInvalidaException(anterior, destino));
        }
        Instant ahora = reloj.instant().truncatedTo(ChronoUnit.MICROS);
        return unidadDeTrabajo.enTransaccion(
                pacientes.cambiarEstado(actual.id(), anterior, destino, ahora)
                        .switchIfEmpty(Mono.error(() -> new TransicionInvalidaException(
                                "El estado del paciente cambió mientras se procesaba la solicitud; consulte y reintente")))
                        .flatMap(actualizado -> auditoria.registrar(EntradaAuditoria.cambioEstado(actualizado, anterior, ahora))
                                .then(Mono.defer(() -> bandejaEventos.encolar(EventoTriaje.cambioEstado(actualizado, anterior, ahora))))
                                .thenReturn(actualizado)))
                .doOnNext(p -> metricas.cambioDeEstado(p.estado()));
    }
}
