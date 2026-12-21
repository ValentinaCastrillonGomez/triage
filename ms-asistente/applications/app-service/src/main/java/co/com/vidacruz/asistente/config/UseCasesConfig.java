package co.com.vidacruz.asistente.config;

import org.springframework.context.annotation.Configuration;

/**
 * Registro explícito de los casos de uso como beans. El dominio no conoce Spring:
 * aquí se ensamblan los casos de uso con sus puertos (adaptadores de infraestructura).
 */
@Configuration
public class UseCasesConfig {
}
