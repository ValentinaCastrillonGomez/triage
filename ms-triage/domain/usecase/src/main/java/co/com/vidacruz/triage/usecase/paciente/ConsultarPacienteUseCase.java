package co.com.vidacruz.triage.usecase.paciente;

import co.com.vidacruz.triage.model.auditoria.EntradaAuditoria;
import co.com.vidacruz.triage.model.exceptions.PacienteNoEncontradoException;
import co.com.vidacruz.triage.model.gateways.AuditoriaRepository;
import co.com.vidacruz.triage.model.gateways.PacienteRepository;
import co.com.vidacruz.triage.model.paciente.Paciente;
import lombok.RequiredArgsConstructor;
import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;

import java.util.UUID;

@RequiredArgsConstructor
public class ConsultarPacienteUseCase {

    private final PacienteRepository pacientes;
    private final AuditoriaRepository auditoria;

    public Mono<Paciente> porId(UUID id) {
        return pacientes.buscarPorId(id)
                .switchIfEmpty(Mono.error(() -> new PacienteNoEncontradoException(id)));
    }

    public Flux<EntradaAuditoria> auditoria(UUID id) {
        return porId(id).thenMany(auditoria.listarPorPaciente(id));
    }
}
