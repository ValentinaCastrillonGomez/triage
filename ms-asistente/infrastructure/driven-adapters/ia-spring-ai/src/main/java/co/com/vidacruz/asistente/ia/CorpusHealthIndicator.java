package co.com.vidacruz.asistente.ia;

import lombok.RequiredArgsConstructor;
import org.springframework.boot.actuate.health.Health;
import org.springframework.boot.actuate.health.HealthIndicator;
import org.springframework.stereotype.Component;

/** Health {@code corpus}: UP cuando el índice de protocolos está listo. Forma parte de la readiness. */
@Component
@RequiredArgsConstructor
public class CorpusHealthIndicator implements HealthIndicator {

    private final IndiceProtocolos indice;

    @Override
    public Health health() {
        return indice.estaListo()
                ? Health.up().withDetail("fragmentos", indice.cantidadFragmentos()).build()
                : Health.down().withDetail("motivo", "indexando corpus").build();
    }
}
