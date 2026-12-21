package co.com.vidacruz.triage.r2dbc;

import co.com.vidacruz.triage.model.gateways.UnidadDeTrabajo;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;
import org.springframework.transaction.reactive.TransactionalOperator;
import reactor.core.publisher.Mono;

@Component
@RequiredArgsConstructor
public class UnidadDeTrabajoR2dbcAdapter implements UnidadDeTrabajo {

    private final TransactionalOperator transactionalOperator;

    @Override
    public <T> Mono<T> enTransaccion(Mono<T> operacion) {
        return transactionalOperator.transactional(operacion);
    }
}
