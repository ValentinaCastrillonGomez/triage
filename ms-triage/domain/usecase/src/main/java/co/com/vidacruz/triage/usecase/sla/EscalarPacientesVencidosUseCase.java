package co.com.vidacruz.triage.usecase.sla;

import co.com.vidacruz.triage.model.auditoria.EntradaAuditoria;
import co.com.vidacruz.triage.model.evento.EventoTriaje;
import co.com.vidacruz.triage.model.gateways.AuditoriaRepository;
import co.com.vidacruz.triage.model.gateways.BandejaEventos;
import co.com.vidacruz.triage.model.gateways.MetricasTriaje;
import co.com.vidacruz.triage.model.gateways.PacienteRepository;
import co.com.vidacruz.triage.model.gateways.UnidadDeTrabajo;
import co.com.vidacruz.triage.model.paciente.Paciente;
import co.com.vidacruz.triage.model.triaje.PoliticaSla;
import lombok.RequiredArgsConstructor;
import reactor.core.publisher.Mono;

import java.time.Clock;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.List;

/**
 * RF-03: escala a los pacientes que superaron su SLA sin entrar a consulta.
 * <p>
 * Idempotencia (RN-03): el repositorio solo devuelve los pacientes que esta ejecución marcó
 * (UPDATE condicional sobre {@code escalado = false AND estado = 'REGISTRADO'}), por lo que un segundo
 * intento no genera evento ni auditoría. Marca, auditoría y evento van en la misma transacción.
 */
@RequiredArgsConstructor
public class EscalarPacientesVencidosUseCase {

    private final PacienteRepository pacientes;
    private final AuditoriaRepository auditoria;
    private final BandejaEventos bandejaEventos;
    private final UnidadDeTrabajo unidadDeTrabajo;
    private final PoliticaSla politicaSla;
    private final MetricasTriaje metricas;
    private final Clock reloj;

    /** @return pacientes escalados en esta ejecución */
    public Mono<List<Paciente>> ejecutar(int lote) {
        Instant ahora = reloj.instant().truncatedTo(ChronoUnit.MICROS);
        return unidadDeTrabajo.enTransaccion(
                        pacientes.escalarVencidos(ahora, politicaSla.factor(), lote)
                                .concatMap(escalado -> auditoria.registrar(EntradaAuditoria.escalamiento(escalado))
                                        .then(Mono.defer(() -> bandejaEventos.encolar(EventoTriaje.escalado(escalado))))
                                        .thenReturn(escalado))
                                .collectList())
                .doOnNext(escalados -> escalados.forEach(p -> metricas.pacienteEscalado(p.nivel())));
    }
}
