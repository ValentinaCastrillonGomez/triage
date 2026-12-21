package co.com.vidacruz.asistente;

import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.boot.test.web.reactive.server.WebTestClientBuilderCustomizer;
import org.springframework.context.annotation.Bean;

/** El WebTestClient de las pruebas envía por defecto la API key de ADMIN (las de autorización la cambian). */
@TestConfiguration(proxyBeanMethods = false)
public class ClienteConApiKey {

    public static final String ENFERMERIA = "it-enfermeria-key";
    public static final String MEDICO = "it-medico-key";
    public static final String ADMIN = "it-admin-key";
    public static final String PROPIEDAD = "asistente.seguridad.api-keys=" + ENFERMERIA + ":ENFERMERIA,"
            + MEDICO + ":MEDICO," + ADMIN + ":ADMIN";

    @Bean
    WebTestClientBuilderCustomizer apiKeyPorDefecto() {
        return builder -> builder.defaultHeader("X-API-Key", ADMIN);
    }
}
