package co.com.vidacruz.asistente;

import com.sun.net.httpserver.HttpServer;
import org.springframework.boot.test.autoconfigure.actuate.observability.AutoConfigureObservability;
import org.springframework.boot.test.autoconfigure.web.reactive.AutoConfigureWebTestClient;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.testcontainers.containers.GenericContainer;
import org.testcontainers.kafka.KafkaContainer;
import org.testcontainers.utility.DockerImageName;

import java.io.IOException;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;

/**
 * Base de integración: Redis y Kafka reales (Testcontainers, singleton), LLM sustituido por {@link ModelosFalsos}
 * y un receptor HTTP local que hace de webhook de Teams/Slack.
 */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT, properties = {
        ClienteConApiKey.PROPIEDAD,
        "spring.ai.openai.api-key=clave-de-prueba",
        "asistente.rag.umbral-similitud=0.25",
        "asistente.alertas.keep-alive=300ms",
        "asistente.alertas.webhook-reintentos=1",
        "logging.structured.format.console="
})
@AutoConfigureWebTestClient
@AutoConfigureObservability
@Import({ModelosFalsos.class, ClienteConApiKey.class})
public abstract class IntegracionBase {

    static final GenericContainer<?> REDIS = new GenericContainer<>(
            DockerImageName.parse("docker.io/library/redis:7-alpine")).withExposedPorts(6379);

    static final KafkaContainer KAFKA = new KafkaContainer(
            DockerImageName.parse("docker.io/apache/kafka:3.9.1").asCompatibleSubstituteFor("apache/kafka"));

    static final List<String> WEBHOOK_RECIBIDOS = new CopyOnWriteArrayList<>();
    static final HttpServer WEBHOOK;

    static {
        REDIS.start();
        KAFKA.start();
        try {
            WEBHOOK = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        } catch (IOException e) {
            throw new IllegalStateException(e);
        }
        WEBHOOK.createContext("/webhook", intercambio -> {
            WEBHOOK_RECIBIDOS.add(new String(intercambio.getRequestBody().readAllBytes(), StandardCharsets.UTF_8));
            intercambio.sendResponseHeaders(200, -1);
            intercambio.close();
        });
        WEBHOOK.start();
    }

    @DynamicPropertySource
    static void propiedades(DynamicPropertyRegistry r) {
        r.add("spring.data.redis.host", REDIS::getHost);
        r.add("spring.data.redis.port", () -> REDIS.getMappedPort(6379));
        r.add("asistente.kafka.bootstrap-servers", KAFKA::getBootstrapServers);
        r.add("asistente.alertas.webhook-url",
                () -> "http://127.0.0.1:" + WEBHOOK.getAddress().getPort() + "/webhook");
    }
}
