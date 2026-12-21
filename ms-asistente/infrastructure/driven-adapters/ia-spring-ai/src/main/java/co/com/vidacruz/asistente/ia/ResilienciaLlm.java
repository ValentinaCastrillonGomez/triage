package co.com.vidacruz.asistente.ia;

import co.com.vidacruz.asistente.model.exceptions.AsistenteNoDisponibleException;
import io.github.resilience4j.circuitbreaker.CallNotPermittedException;
import io.github.resilience4j.circuitbreaker.CircuitBreaker;
import io.github.resilience4j.circuitbreaker.CircuitBreakerRegistry;
import io.github.resilience4j.reactor.circuitbreaker.operator.CircuitBreakerOperator;
import io.github.resilience4j.reactor.retry.RetryOperator;
import io.github.resilience4j.reactor.timelimiter.TimeLimiterOperator;
import io.github.resilience4j.retry.Retry;
import io.github.resilience4j.retry.RetryRegistry;
import io.github.resilience4j.timelimiter.TimeLimiter;
import io.github.resilience4j.timelimiter.TimeLimiterRegistry;
import io.micrometer.core.instrument.MeterRegistry;
import io.micrometer.core.instrument.Timer;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;
import reactor.core.publisher.Mono;
import reactor.core.scheduler.Schedulers;

import java.util.concurrent.Callable;

/**
 * Protege toda llamada al proveedor de IA:
 * <ol>
 *   <li>La llamada bloqueante del cliente HTTP de Spring AI corre en {@code boundedElastic}, nunca en el event loop.</li>
 *   <li>{@code TimeLimiter} -> {@code CircuitBreaker} -> {@code Retry} (instancias {@code llm} en application.yaml).</li>
 *   <li>Cualquier falla, o el circuito abierto, se traduce a {@link AsistenteNoDisponibleException} (-> 503).</li>
 *   <li>Mide la latencia en {@code asistente.llm.latencia{operacion,resultado}}.</li>
 * </ol>
 */
@Slf4j
@Component
public class ResilienciaLlm {

    static final String INSTANCIA = "llm";

    private final CircuitBreaker circuitBreaker;
    private final TimeLimiter timeLimiter;
    private final Retry retry;
    private final MeterRegistry meterRegistry;

    public ResilienciaLlm(CircuitBreakerRegistry circuitBreakers, TimeLimiterRegistry timeLimiters,
                          RetryRegistry retries, MeterRegistry meterRegistry) {
        this.circuitBreaker = circuitBreakers.circuitBreaker(INSTANCIA);
        this.timeLimiter = timeLimiters.timeLimiter(INSTANCIA);
        this.retry = retries.retry(INSTANCIA);
        this.meterRegistry = meterRegistry;
    }

    public <T> Mono<T> ejecutar(String operacion, Callable<T> llamadaBloqueante) {
        return Mono.defer(() -> {
                    Timer.Sample muestra = Timer.start(meterRegistry);
                    return Mono.fromCallable(llamadaBloqueante)
                            .subscribeOn(Schedulers.boundedElastic())
                            .doOnSuccess(r -> registrar(muestra, operacion, "ok"))
                            .doOnError(e -> registrar(muestra, operacion, "error"));
                })
                .transformDeferred(TimeLimiterOperator.of(timeLimiter))
                .transformDeferred(CircuitBreakerOperator.of(circuitBreaker))
                .transformDeferred(RetryOperator.of(retry))
                .onErrorMap(e -> !(e instanceof AsistenteNoDisponibleException), e -> {
                    if (e instanceof CallNotPermittedException) {
                        log.warn("Circuito '{}' abierto: se omite la llamada de {}", INSTANCIA, operacion);
                    } else {
                        log.warn("Falla del proveedor de IA en {}: {}", operacion, e.toString());
                    }
                    return new AsistenteNoDisponibleException("El proveedor de IA no está disponible", e);
                });
    }

    private void registrar(Timer.Sample muestra, String operacion, String resultado) {
        muestra.stop(Timer.builder("asistente.llm.latencia")
                .description("Latencia de las llamadas al proveedor de IA")
                .tag("operacion", operacion)
                .tag("resultado", resultado)
                .publishPercentileHistogram()
                .register(meterRegistry));
    }
}
