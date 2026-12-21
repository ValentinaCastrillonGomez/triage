package co.com.vidacruz.triage.model.gateways;

import co.com.vidacruz.triage.model.paciente.EstadoClinico;
import co.com.vidacruz.triage.model.paciente.Paciente;
import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;

import java.time.Instant;
import java.util.UUID;

public interface PacienteRepository {

    Mono<Paciente> guardar(Paciente paciente);

    Mono<Paciente> buscarPorId(UUID id);

    /**
     * Cambia el estado solo si el paciente sigue en {@code estadoEsperado} (actualización condicional atómica).
     *
     * @return el paciente actualizado, o vacío si el estado ya no era el esperado
     */
    Mono<Paciente> cambiarEstado(UUID id, EstadoClinico estadoEsperado, EstadoClinico nuevo, Instant momento);

    /**
     * Marca como escalados (RN-03) los pacientes en REGISTRADO, no escalados, cuyo SLA (multiplicado por
     * {@code factorSla}) ya venció en {@code ahora}. La operación es atómica: cada paciente se devuelve
     * una sola vez aunque se invoque en paralelo desde varias réplicas.
     *
     * @return solo los pacientes que esta invocación escaló
     */
    Flux<Paciente> escalarVencidos(Instant ahora, double factorSla, int lote);
}
