package co.com.vidacruz.triage.kafka;

import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.boot.context.properties.bind.DefaultValue;

import java.time.Duration;
import java.util.Map;

/**
 * @param bootstrapServers servidores Kafka
 * @param topic            topic de eventos de triaje
 * @param timeoutEnvio     tiempo máximo para que el broker confirme un envío
 * @param adicionales      propiedades extra del productor (por ejemplo SASL para Event Hubs)
 */
@ConfigurationProperties("triage.kafka")
public record ProductorEventosProperties(
        @DefaultValue("localhost:29092") String bootstrapServers,
        @DefaultValue("triaje.eventos") String topic,
        @DefaultValue("10s") Duration timeoutEnvio,
        Map<String, String> adicionales) {
}
