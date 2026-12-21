package co.com.vidacruz.triage;

import org.springframework.boot.test.autoconfigure.actuate.observability.AutoConfigureObservability;
import org.springframework.boot.test.autoconfigure.web.reactive.AutoConfigureWebTestClient;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.testcontainers.containers.PostgreSQLContainer;
import org.testcontainers.kafka.KafkaContainer;
import org.testcontainers.utility.DockerImageName;

/**
 * Base de las pruebas de integración: PostgreSQL y Kafka reales (Testcontainers), compartidos
 * por todas las clases (patrón singleton) para que el contexto de Spring se reutilice.
 */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT, properties = {
        ClienteConApiKey.PROPIEDAD,
        "triage.outbox.intervalo=200ms",
        // El escalamiento se invoca explícitamente en EscalamientoIT para controlar el momento
        "triage.sla.monitor.habilitado=false",
        "logging.structured.format.console="
})
@AutoConfigureWebTestClient
@AutoConfigureObservability
@Import(ClienteConApiKey.class)
public abstract class IntegracionBase {

    static final PostgreSQLContainer<?> POSTGRES = new PostgreSQLContainer<>(
            DockerImageName.parse("docker.io/library/postgres:16-alpine").asCompatibleSubstituteFor("postgres"));

    static final KafkaContainer KAFKA = new KafkaContainer(
            DockerImageName.parse("docker.io/apache/kafka:3.9.1").asCompatibleSubstituteFor("apache/kafka"));

    static {
        POSTGRES.start();
        KAFKA.start();
    }

    @DynamicPropertySource
    static void propiedades(DynamicPropertyRegistry r) {
        String hostPuerto = POSTGRES.getHost() + ":" + POSTGRES.getMappedPort(PostgreSQLContainer.POSTGRESQL_PORT);
        r.add("spring.r2dbc.url", () -> "r2dbc:postgresql://" + hostPuerto + "/" + POSTGRES.getDatabaseName());
        r.add("spring.r2dbc.username", POSTGRES::getUsername);
        r.add("spring.r2dbc.password", POSTGRES::getPassword);
        r.add("spring.flyway.url", POSTGRES::getJdbcUrl);
        r.add("spring.flyway.user", POSTGRES::getUsername);
        r.add("spring.flyway.password", POSTGRES::getPassword);
        r.add("triage.kafka.bootstrap-servers", KAFKA::getBootstrapServers);
    }
}
