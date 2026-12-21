package co.com.vidacruz.triage.jobs;

import co.com.vidacruz.triage.usecase.sla.EscalarPacientesVencidosUseCase;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.stereotype.Component;
import reactor.core.publisher.Mono;

import java.time.Duration;

/**
 * RF-03: evalúa periódicamente a los pacientes en espera y escala a los que superaron su SLA.
 * Es seguro con varias réplicas: la idempotencia la garantiza el UPDATE condicional.
 */
@Slf4j
@Component
@ConditionalOnProperty(value = "triage.sla.monitor.habilitado", havingValue = "true", matchIfMissing = true)
public class SlaMonitorJob extends TrabajoPeriodico {

    private final EscalarPacientesVencidosUseCase escalarPacientes;
    private final int lote;

    public SlaMonitorJob(EscalarPacientesVencidosUseCase escalarPacientes,
                         @Value("${triage.sla.monitor.intervalo:30s}") Duration intervalo,
                         @Value("${triage.sla.monitor.lote:200}") int lote) {
        super("sla-monitor", intervalo);
        this.escalarPacientes = escalarPacientes;
        this.lote = lote;
    }

    @Override
    protected Mono<?> ejecutarCiclo() {
        return escalarPacientes.ejecutar(lote)
                .doOnNext(escalados -> escalados.forEach(p -> log.warn(
                        "Paciente {} escalado: nivel {} superó su SLA de {} min", p.id(), p.nivel(), p.slaMinutos())));
    }
}
