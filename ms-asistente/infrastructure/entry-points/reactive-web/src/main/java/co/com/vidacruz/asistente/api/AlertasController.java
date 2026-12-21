package co.com.vidacruz.asistente.api;

import co.com.vidacruz.asistente.model.alerta.AlertaEscalamiento;
import co.com.vidacruz.asistente.usecase.alertas.SuscribirAlertasUseCase;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.MediaType;
import org.springframework.http.codec.ServerSentEvent;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;
import reactor.core.publisher.Flux;

import java.time.Duration;
import java.util.UUID;

/**
 * RF-06: alertas de escalamiento en tiempo real por Server-Sent Events.
 * Envía un comentario de keep-alive periódico para que proxies e ingress no corten la conexión inactiva.
 */
@RestController
@RequestMapping("/alertas")
public class AlertasController {

    private final SuscribirAlertasUseCase suscribirAlertas;
    private final Duration keepAlive;

    public AlertasController(SuscribirAlertasUseCase suscribirAlertas,
                             @Value("${asistente.alertas.keep-alive:15s}") Duration keepAlive) {
        this.suscribirAlertas = suscribirAlertas;
        this.keepAlive = keepAlive;
    }

    @GetMapping(path = "/stream", produces = MediaType.TEXT_EVENT_STREAM_VALUE)
    public Flux<ServerSentEvent<AlertaEscalamiento>> stream(
            @RequestHeader(name = "Last-Event-ID", required = false) String ultimoEventId) {
        Flux<ServerSentEvent<AlertaEscalamiento>> alertas = suscribirAlertas.suscribir(parsear(ultimoEventId))
                .map(a -> ServerSentEvent.builder(a).id(a.eventId().toString()).event("paciente_escalado").build());
        Flux<ServerSentEvent<AlertaEscalamiento>> latidos = Flux.interval(keepAlive)
                .map(i -> ServerSentEvent.<AlertaEscalamiento>builder().comment("keep-alive").build());
        return Flux.merge(alertas, latidos);
    }

    private static UUID parsear(String valor) {
        try {
            return valor == null || valor.isBlank() ? null : UUID.fromString(valor.trim());
        } catch (IllegalArgumentException e) {
            return null;
        }
    }
}
