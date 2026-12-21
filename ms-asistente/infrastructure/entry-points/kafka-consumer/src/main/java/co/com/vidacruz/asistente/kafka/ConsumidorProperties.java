package co.com.vidacruz.asistente.kafka;

import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.boot.context.properties.bind.DefaultValue;

import java.util.Map;

/**
 * @param habilitado       permite apagar el consumo (por ejemplo, en pruebas aisladas)
 * @param adicionales      propiedades extra del cliente Kafka (por ejemplo SASL para Event Hubs)
 */
@ConfigurationProperties("asistente.kafka")
public record ConsumidorProperties(
        @DefaultValue("true") boolean habilitado,
        @DefaultValue("localhost:29092") String bootstrapServers,
        @DefaultValue("triaje.eventos") String topic,
        @DefaultValue("triaje.eventos.dlq") String topicDlq,
        @DefaultValue("asistente-vista-urgencias") String grupoVista,
        @DefaultValue("asistente-alertas") String grupoAlertas,
        Map<String, String> adicionales) {
}
