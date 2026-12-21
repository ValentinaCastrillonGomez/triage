package co.com.vidacruz.asistente.kafka;

import co.com.vidacruz.asistente.model.evento.EventoTriaje;
import co.com.vidacruz.asistente.usecase.alertas.NotificarEscalamientoUseCase;
import co.com.vidacruz.asistente.usecase.urgencias.ActualizarVistaUrgenciasUseCase;
import io.micrometer.core.instrument.MeterRegistry;
import io.micrometer.observation.Observation;
import io.micrometer.observation.ObservationRegistry;
import io.micrometer.observation.contextpropagation.ObservationThreadLocalAccessor;
import reactor.kafka.receiver.observation.KafkaReceiverObservation;
import reactor.kafka.receiver.observation.KafkaRecordReceiverContext;
import lombok.extern.slf4j.Slf4j;
import org.apache.kafka.clients.consumer.ConsumerConfig;
import org.apache.kafka.clients.producer.ProducerConfig;
import org.apache.kafka.clients.producer.ProducerRecord;
import org.apache.kafka.common.serialization.StringDeserializer;
import org.apache.kafka.common.serialization.StringSerializer;
import org.springframework.context.SmartLifecycle;
import org.springframework.stereotype.Component;
import reactor.core.Disposable;
import reactor.core.Disposables;
import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;
import reactor.kafka.receiver.KafkaReceiver;
import reactor.kafka.receiver.ReceiverOptions;
import reactor.kafka.receiver.ReceiverRecord;
import reactor.kafka.sender.KafkaSender;
import reactor.kafka.sender.SenderOptions;
import reactor.kafka.sender.SenderRecord;
import reactor.util.retry.Retry;

import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.function.Function;

/**
 * Consume {@code triaje.eventos} con reactor-kafka (RF-04 B y RF-06). Hay dos consumer groups independientes:
 * la vista de urgencias y las alertas avanzan cada uno a su ritmo y una falla en uno no detiene al otro.
 * <ul>
 *   <li><b>Backpressure:</b> los registros se procesan con {@code concatMap} (uno a la vez, en orden), así que
 *       el receptor solo pide más mensajes a Kafka cuando el anterior terminó.</li>
 *   <li><b>Commit manual:</b> el offset se confirma ({@code acknowledge}) solo después de procesar.</li>
 *   <li><b>Errores transitorios</b> (por ejemplo Redis caído): reintento con backoff; si persisten, se reinicia
 *       el receptor desde el último offset confirmado (el reprocesamiento es idempotente).</li>
 *   <li><b>Mensajes inválidos:</b> van a la DLQ {@code triaje.eventos.dlq} y se confirman, para no bloquear la partición.</li>
 * </ul>
 */
@Slf4j
@Component
public class ConsumidorEventosTriaje implements SmartLifecycle {

    private final ConsumidorProperties props;
    private final LectorEventos lector;
    private final ActualizarVistaUrgenciasUseCase actualizarVista;
    private final NotificarEscalamientoUseCase notificarEscalamiento;
    private final MeterRegistry meterRegistry;
    private final ObservationRegistry observationRegistry;
    private final Disposable.Composite suscripciones = Disposables.composite();
    private volatile boolean corriendo;
    private KafkaSender<String, String> dlq;

    public ConsumidorEventosTriaje(ConsumidorProperties props, LectorEventos lector,
                                   ActualizarVistaUrgenciasUseCase actualizarVista,
                                   NotificarEscalamientoUseCase notificarEscalamiento,
                                   MeterRegistry meterRegistry,
                                   ObservationRegistry observationRegistry) {
        this.props = props;
        this.lector = lector;
        this.actualizarVista = actualizarVista;
        this.notificarEscalamiento = notificarEscalamiento;
        this.meterRegistry = meterRegistry;
        this.observationRegistry = observationRegistry;
    }

    @Override
    public void start() {
        if (!props.habilitado()) {
            log.info("Consumo de Kafka deshabilitado");
            return;
        }
        dlq = KafkaSender.create(SenderOptions.create(configProductor()));
        suscripciones.add(consumir(props.grupoVista(), actualizarVista::procesar));
        suscripciones.add(consumir(props.grupoAlertas(), notificarEscalamiento::procesar));
        corriendo = true;
        log.info("Consumiendo {} con los grupos {} y {}", props.topic(), props.grupoVista(), props.grupoAlertas());
    }

    private Disposable consumir(String grupo, Function<EventoTriaje, Mono<Void>> manejador) {
        Map<String, Object> config = configConsumidor(grupo);
        ReceiverOptions<String, String> opciones = ReceiverOptions.<String, String>create(config)
                .subscription(List.of(props.topic()))
                .commitInterval(Duration.ofSeconds(1));
        return Flux.defer(() -> KafkaReceiver.create(opciones).receive())
                .concatMap(registro -> procesarObservado(grupo, registro, manejador).thenReturn(registro))
                .doOnNext(registro -> registro.receiverOffset().acknowledge())
                .doOnError(e -> log.error("Consumidor {} detenido por error; se reiniciará: {}", grupo, e.toString()))
                .retryWhen(Retry.backoff(Long.MAX_VALUE, Duration.ofSeconds(1)).maxBackoff(Duration.ofSeconds(30)))
                .subscribe();
    }

    /**
     * Trazado distribuido: crea una observación por mensaje que continúa la traza recibida en el header
     * {@code traceparent} (publicado por el outbox de ms-triage). Así el traceId de la petición original aparece
     * en los logs y spans del procesamiento en el asistente.
     */
    private Mono<Void> procesarObservado(String grupo, ReceiverRecord<String, String> registro,
                                         Function<EventoTriaje, Mono<Void>> manejador) {
        Observation observacion = KafkaReceiverObservation.RECEIVER_OBSERVATION.start(null,
                KafkaReceiverObservation.DefaultKafkaReceiverObservationConvention.INSTANCE,
                () -> new KafkaRecordReceiverContext(registro, grupo, props.bootstrapServers()), observationRegistry);
        return procesar(grupo, registro, manejador)
                .doOnError(observacion::error)
                .doFinally(senal -> observacion.stop())
                .contextWrite(ctx -> ctx.put(ObservationThreadLocalAccessor.KEY, observacion));
    }

    private Mono<Void> procesar(String grupo, ReceiverRecord<String, String> registro,
                                Function<EventoTriaje, Mono<Void>> manejador) {
        return Mono.fromCallable(() -> lector.leer(registro.value()))
                .flatMap(evento -> evento
                        .map(e -> manejador.apply(e)
                                .retryWhen(Retry.backoff(3, Duration.ofMillis(200)))
                                .doOnSuccess(v -> {
                                    contar(grupo, "procesado");
                                    log.debug("[{}] Evento {} {} procesado", grupo, e.tipo().codigo(), e.eventId());
                                }))
                        .orElseGet(() -> {
                            contar(grupo, "ignorado");
                            return Mono.empty();
                        }))
                .onErrorResume(LectorEventos.EventoInvalidoException.class, e -> enviarADlq(grupo, registro, e));
    }

    private Mono<Void> enviarADlq(String grupo, ReceiverRecord<String, String> registro, Exception error) {
        log.warn("Evento inválido en {}-{}@{} → DLQ: {}", registro.topic(), registro.partition(), registro.offset(),
                error.getMessage());
        contar(grupo, "dlq");
        // Solo uno de los grupos reenvía a la DLQ para no duplicar el mensaje
        if (!grupo.equals(props.grupoVista())) {
            return Mono.empty();
        }
        ProducerRecord<String, String> pr = new ProducerRecord<>(props.topicDlq(), registro.key(), registro.value());
        pr.headers().add("error", String.valueOf(error.getMessage()).getBytes(StandardCharsets.UTF_8));
        pr.headers().add("origen", "%s-%d@%d".formatted(registro.topic(), registro.partition(), registro.offset())
                .getBytes(StandardCharsets.UTF_8));
        return dlq.send(Mono.just(SenderRecord.create(pr, registro.offset()))).then();
    }

    private void contar(String grupo, String resultado) {
        meterRegistry.counter("asistente.eventos.consumidos", "grupo", grupo, "resultado", resultado).increment();
    }

    private Map<String, Object> configConsumidor(String grupo) {
        Map<String, Object> c = new HashMap<>();
        c.put(ConsumerConfig.BOOTSTRAP_SERVERS_CONFIG, props.bootstrapServers());
        c.put(ConsumerConfig.GROUP_ID_CONFIG, grupo);
        c.put(ConsumerConfig.CLIENT_ID_CONFIG, "ms-asistente-" + grupo);
        c.put(ConsumerConfig.KEY_DESERIALIZER_CLASS_CONFIG, StringDeserializer.class);
        c.put(ConsumerConfig.VALUE_DESERIALIZER_CLASS_CONFIG, StringDeserializer.class);
        // Vista vacía o grupo nuevo: reconstruir desde el inicio del topic (retención 7 días)
        c.put(ConsumerConfig.AUTO_OFFSET_RESET_CONFIG, "earliest");
        c.put(ConsumerConfig.ENABLE_AUTO_COMMIT_CONFIG, false);
        c.put(ConsumerConfig.MAX_POLL_RECORDS_CONFIG, 100);
        if (props.adicionales() != null) {
            c.putAll(props.adicionales());
        }
        return c;
    }

    private Map<String, Object> configProductor() {
        Map<String, Object> c = new HashMap<>();
        c.put(ProducerConfig.BOOTSTRAP_SERVERS_CONFIG, props.bootstrapServers());
        c.put(ProducerConfig.CLIENT_ID_CONFIG, "ms-asistente-dlq");
        c.put(ProducerConfig.KEY_SERIALIZER_CLASS_CONFIG, StringSerializer.class);
        c.put(ProducerConfig.VALUE_SERIALIZER_CLASS_CONFIG, StringSerializer.class);
        c.put(ProducerConfig.ACKS_CONFIG, "all");
        if (props.adicionales() != null) {
            c.putAll(props.adicionales());
        }
        return c;
    }

    @Override
    public void stop() {
        suscripciones.dispose();
        if (dlq != null) {
            dlq.close();
        }
        corriendo = false;
    }

    @Override
    public boolean isRunning() {
        return corriendo;
    }
}
