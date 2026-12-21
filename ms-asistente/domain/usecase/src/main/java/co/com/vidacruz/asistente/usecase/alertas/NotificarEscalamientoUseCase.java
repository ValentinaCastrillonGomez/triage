package co.com.vidacruz.asistente.usecase.alertas;

import co.com.vidacruz.asistente.model.alerta.AlertaEscalamiento;
import co.com.vidacruz.asistente.model.evento.EventoTriaje;
import co.com.vidacruz.asistente.model.evento.TipoEventoTriaje;
import co.com.vidacruz.asistente.model.gateways.CanalAlertas;
import co.com.vidacruz.asistente.model.gateways.MetricasAsistente;
import co.com.vidacruz.asistente.model.gateways.NotificadorExterno;
import co.com.vidacruz.asistente.model.gateways.RegistroAlertas;
import lombok.RequiredArgsConstructor;
import reactor.core.publisher.Mono;

/**
 * RF-06: alerta al equipo médico cuando un paciente es escalado.
 * <ul>
 *   <li>Deduplica por {@code eventId}: una re-entrega del evento no genera una segunda alerta.</li>
 *   <li>Publica en tiempo real (SSE) y en el canal externo (webhook). Una falla del canal externo,
 *       ya reintentada por su adaptador, no impide la alerta en tiempo real.</li>
 *   <li>Registra la alerta (dedupe + historial) solo después de notificar: si el proceso cae antes,
 *       el evento se vuelve a procesar (at-least-once).</li>
 * </ul>
 */
@RequiredArgsConstructor
public class NotificarEscalamientoUseCase {

    private final RegistroAlertas registro;
    private final CanalAlertas canal;
    private final NotificadorExterno notificadorExterno;
    private final MetricasAsistente metricas;

    public Mono<Void> procesar(EventoTriaje evento) {
        if (evento.tipo() != TipoEventoTriaje.PACIENTE_ESCALADO) {
            return Mono.empty();
        }
        return registro.yaNotificada(evento.eventId())
                .filter(yaNotificada -> !yaNotificada)
                .map(nueva -> AlertaEscalamiento.desde(evento))
                .flatMap(alerta -> Mono.fromRunnable(() -> canal.publicar(alerta))
                        .then(notificadorExterno.notificar(alerta).onErrorResume(e -> Mono.empty()))
                        .then(Mono.defer(() -> registro.registrar(alerta)))
                        .doOnSuccess(v -> metricas.alertaEmitida(alerta.nivel())));
    }
}
