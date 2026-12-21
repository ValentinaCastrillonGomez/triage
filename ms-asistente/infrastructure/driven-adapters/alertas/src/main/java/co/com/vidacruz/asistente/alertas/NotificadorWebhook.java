package co.com.vidacruz.asistente.alertas;

import co.com.vidacruz.asistente.model.alerta.AlertaEscalamiento;
import co.com.vidacruz.asistente.model.gateways.NotificadorExterno;
import io.github.resilience4j.circuitbreaker.CircuitBreaker;
import io.github.resilience4j.circuitbreaker.CircuitBreakerRegistry;
import io.github.resilience4j.reactor.circuitbreaker.operator.CircuitBreakerOperator;
import io.micrometer.core.instrument.MeterRegistry;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.MediaType;
import org.springframework.stereotype.Component;
import org.springframework.web.reactive.function.client.WebClient;
import reactor.core.publisher.Mono;
import reactor.util.retry.Retry;

import java.time.Duration;
import java.util.LinkedHashMap;
import java.util.Map;

/**
 * Webhook saliente (Teams / Slack / Discord). Deshabilitado si {@code asistente.alertas.webhook-url} está vacío.
 * <p>
 * El cuerpo incluye {@code text} (Slack/Teams) y {@code content} (Discord) más los datos estructurados.
 * Reintenta con backoff y tiene circuit breaker propio ({@code webhook}); si finalmente falla, registra el
 * error y la métrica {@code asistente.alertas.webhook{resultado="error"}}.
 */
@Slf4j
@Component
public class NotificadorWebhook implements NotificadorExterno {

    private final WebClient webClient;
    private final String url;
    private final CircuitBreaker circuitBreaker;
    private final MeterRegistry meterRegistry;
    private final int reintentos;

    public NotificadorWebhook(WebClient.Builder builder,
                              @Value("${asistente.alertas.webhook-url:}") String url,
                              @Value("${asistente.alertas.webhook-reintentos:3}") int reintentos,
                              CircuitBreakerRegistry circuitBreakers,
                              MeterRegistry meterRegistry) {
        this.webClient = builder.build();
        this.url = url == null ? "" : url.trim();
        this.reintentos = reintentos;
        this.circuitBreaker = circuitBreakers.circuitBreaker("webhook");
        this.meterRegistry = meterRegistry;
        if (this.url.isEmpty()) {
            log.info("Webhook de alertas deshabilitado (ALERTAS_WEBHOOK_URL vacío)");
        }
    }

    @Override
    public Mono<Void> notificar(AlertaEscalamiento alerta) {
        if (url.isEmpty()) {
            return Mono.empty();
        }
        return webClient.post().uri(url)
                .contentType(MediaType.APPLICATION_JSON)
                .bodyValue(cuerpo(alerta))
                .retrieve()
                .toBodilessEntity()
                .timeout(Duration.ofSeconds(5))
                .retryWhen(Retry.backoff(reintentos, Duration.ofMillis(300)).maxBackoff(Duration.ofSeconds(3)))
                .transformDeferred(CircuitBreakerOperator.of(circuitBreaker))
                .doOnSuccess(r -> contar("ok"))
                .doOnError(e -> {
                    contar("error");
                    log.error("No se pudo enviar la alerta {} al webhook: {}", alerta.eventId(), e.toString());
                })
                .then();
    }

    private static Map<String, Object> cuerpo(AlertaEscalamiento a) {
        Map<String, Object> cuerpo = new LinkedHashMap<>();
        cuerpo.put("text", a.mensaje());
        cuerpo.put("content", a.mensaje());
        cuerpo.put("tipo", "paciente_escalado");
        cuerpo.put("eventId", a.eventId().toString());
        cuerpo.put("pacienteId", a.pacienteId().toString());
        cuerpo.put("nivel", a.nivel().name());
        cuerpo.put("slaMinutos", a.slaMinutos());
        cuerpo.put("minutosEsperando", a.minutosEsperando());
        cuerpo.put("fechaEscalamiento", String.valueOf(a.fechaEscalamiento()));
        return cuerpo;
    }

    private void contar(String resultado) {
        meterRegistry.counter("asistente.alertas.webhook", "resultado", resultado).increment();
    }
}
