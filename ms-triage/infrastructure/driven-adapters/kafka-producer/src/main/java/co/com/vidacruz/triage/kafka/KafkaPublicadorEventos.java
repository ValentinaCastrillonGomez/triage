package co.com.vidacruz.triage.kafka;

import co.com.vidacruz.triage.model.evento.EventoPendiente;
import co.com.vidacruz.triage.model.gateways.PublicadorEventos;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.apache.kafka.clients.producer.Producer;
import org.apache.kafka.clients.producer.ProducerRecord;
import org.apache.kafka.clients.producer.RecordMetadata;
import org.springframework.stereotype.Component;
import reactor.core.publisher.Mono;
import reactor.core.scheduler.Schedulers;

import static java.nio.charset.StandardCharsets.UTF_8;

/**
 * Publica eventos con clave {@code pacienteId} (orden por paciente garantizado por partición).
 * <p>
 * {@code KafkaProducer.send} es asíncrono, pero puede bloquear hasta {@code max.block.ms} mientras obtiene
 * metadatos del broker; por eso se suscribe en {@code boundedElastic} y nunca en el event loop.
 */
@Slf4j
@Component
@RequiredArgsConstructor
public class KafkaPublicadorEventos implements PublicadorEventos {

    private final Producer<String, String> producer;
    private final ProductorEventosProperties props;

    @Override
    public Mono<Void> publicar(EventoPendiente evento) {
        return Mono.<RecordMetadata>create(sink -> {
                    ProducerRecord<String, String> registro =
                            new ProducerRecord<>(props.topic(), evento.pacienteId().toString(), evento.payload());
                    registro.headers()
                            .add("eventType", evento.tipo().getBytes(UTF_8))
                            .add("eventId", evento.id().toString().getBytes(UTF_8))
                            .add("contentType", "application/json".getBytes(UTF_8));
                    if (evento.traceparent() != null) {
                        registro.headers().add("traceparent", evento.traceparent().getBytes(UTF_8));
                    }
                    producer.send(registro, (metadata, error) -> {
                        if (error != null) {
                            sink.error(error);
                        } else {
                            sink.success(metadata);
                        }
                    });
                })
                .subscribeOn(Schedulers.boundedElastic())
                .timeout(props.timeoutEnvio().plusSeconds(1))
                .doOnSuccess(md -> log.debug("Evento {} ({}) publicado en {}-{}@{}",
                        evento.id(), evento.tipo(), md.topic(), md.partition(), md.offset()))
                .doOnError(e -> log.warn("No se pudo publicar el evento {} ({}): {}",
                        evento.id(), evento.tipo(), e.toString()))
                .then();
    }
}
