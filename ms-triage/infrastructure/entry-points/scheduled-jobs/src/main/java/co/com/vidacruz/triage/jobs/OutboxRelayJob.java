package co.com.vidacruz.triage.jobs;

import co.com.vidacruz.triage.usecase.evento.PublicarEventosPendientesUseCase;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.stereotype.Component;
import reactor.core.publisher.Mono;

import java.time.Duration;

/** Relay periódico del transactional outbox hacia Kafka. */
@Slf4j
@Component
@ConditionalOnProperty(value = "triage.outbox.habilitado", havingValue = "true", matchIfMissing = true)
public class OutboxRelayJob extends TrabajoPeriodico {

    private final PublicarEventosPendientesUseCase publicarEventos;
    private final int lote;

    public OutboxRelayJob(PublicarEventosPendientesUseCase publicarEventos,
                          @Value("${triage.outbox.intervalo:500ms}") Duration intervalo,
                          @Value("${triage.outbox.lote:100}") int lote) {
        super("outbox-relay", intervalo);
        this.publicarEventos = publicarEventos;
        this.lote = lote;
    }

    @Override
    protected Mono<?> ejecutarCiclo() {
        return publicarEventos.ejecutar(lote)
                .doOnNext(n -> {
                    if (n > 0) {
                        log.debug("Outbox: {} eventos publicados", n);
                    }
                });
    }
}
