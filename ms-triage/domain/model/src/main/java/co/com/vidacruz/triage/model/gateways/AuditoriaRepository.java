package co.com.vidacruz.triage.model.gateways;

import co.com.vidacruz.triage.model.auditoria.EntradaAuditoria;
import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;

import java.util.UUID;

/** Auditoría clínica de solo inserción (RN-04): no existe operación de borrado ni de modificación. */
public interface AuditoriaRepository {

    Mono<EntradaAuditoria> registrar(EntradaAuditoria entrada);

    Flux<EntradaAuditoria> listarPorPaciente(UUID pacienteId);
}
