package co.com.vidacruz.triage.api.seguridad;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.core.io.buffer.DataBuffer;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpMethod;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.security.authentication.BadCredentialsException;
import org.springframework.security.authentication.ReactiveAuthenticationManager;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.config.annotation.web.reactive.EnableWebFluxSecurity;
import org.springframework.security.config.web.server.SecurityWebFiltersOrder;
import org.springframework.security.config.web.server.ServerHttpSecurity;
import org.springframework.security.core.Authentication;
import org.springframework.security.web.server.SecurityWebFilterChain;
import org.springframework.security.web.server.ServerAuthenticationEntryPoint;
import org.springframework.security.web.server.authentication.AuthenticationWebFilter;
import org.springframework.security.web.server.authentication.ServerAuthenticationConverter;
import org.springframework.security.web.server.authentication.ServerAuthenticationEntryPointFailureHandler;
import org.springframework.security.web.server.authorization.ServerAccessDeniedHandler;
import org.springframework.security.web.server.context.NoOpServerSecurityContextRepository;
import org.springframework.web.server.ServerWebExchange;
import reactor.core.publisher.Mono;

import java.nio.charset.StandardCharsets;

/**
 * Autenticación por API key y autorización por rol:
 * <pre>
 * POST  /triage/pacientes              ENFERMERIA, ADMIN
 * PATCH /triage/pacientes/{id}/estado  ENFERMERIA, MEDICO, ADMIN
 * GET   /triage/pacientes/**           ENFERMERIA, MEDICO, ADMIN
 * GET   /triage/reportes/**            ADMIN
 * /actuator/health/**                  público (probes)
 * /actuator/**                         ADMIN
 * </pre>
 * Sin estado: no hay sesión ni cookies, así que CSRF no aplica.
 */
@Configuration
@EnableWebFluxSecurity
public class SeguridadConfig {

    public static final String HEADER = "X-API-Key";

    @Bean
    public RegistroApiKeys registroApiKeys(@Value("${triage.seguridad.api-keys:}") String configuracion) {
        return new RegistroApiKeys(configuracion);
    }

    @Bean
    public SecurityWebFilterChain cadenaSeguridad(ServerHttpSecurity http, RegistroApiKeys registro) {
        ServerAuthenticationEntryPoint noAutenticado = (exchange, e) -> problema(exchange, HttpStatus.UNAUTHORIZED,
                "No autenticado", "Falta el header " + HEADER + " o la clave no es válida");
        ServerAccessDeniedHandler sinPermiso = (exchange, e) -> problema(exchange, HttpStatus.FORBIDDEN,
                "Sin permiso", "El rol de la API key no permite esta operación");

        AuthenticationWebFilter filtroApiKey = new AuthenticationWebFilter(autenticador(registro));
        filtroApiKey.setServerAuthenticationConverter(convertidor());
        filtroApiKey.setAuthenticationFailureHandler(new ServerAuthenticationEntryPointFailureHandler(noAutenticado));
        filtroApiKey.setSecurityContextRepository(NoOpServerSecurityContextRepository.getInstance());

        return http
                .csrf(ServerHttpSecurity.CsrfSpec::disable)
                .httpBasic(ServerHttpSecurity.HttpBasicSpec::disable)
                .formLogin(ServerHttpSecurity.FormLoginSpec::disable)
                .logout(ServerHttpSecurity.LogoutSpec::disable)
                .securityContextRepository(NoOpServerSecurityContextRepository.getInstance())
                .exceptionHandling(e -> e.authenticationEntryPoint(noAutenticado).accessDeniedHandler(sinPermiso))
                .addFilterAt(filtroApiKey, SecurityWebFiltersOrder.AUTHENTICATION)
                .authorizeExchange(a -> a
                        .pathMatchers("/actuator/health/**").permitAll()
                        .pathMatchers("/actuator/**").hasRole("ADMIN")
                        .pathMatchers(HttpMethod.POST, "/triage/pacientes").hasAnyRole("ENFERMERIA", "ADMIN")
                        .pathMatchers(HttpMethod.PATCH, "/triage/pacientes/*/estado")
                        .hasAnyRole("ENFERMERIA", "MEDICO", "ADMIN")
                        .pathMatchers(HttpMethod.GET, "/triage/pacientes/**")
                        .hasAnyRole("ENFERMERIA", "MEDICO", "ADMIN")
                        .pathMatchers(HttpMethod.GET, "/triage/reportes/**").hasRole("ADMIN")
                        .anyExchange().authenticated())
                .build();
    }

    private static ServerAuthenticationConverter convertidor() {
        return exchange -> Mono.justOrEmpty(exchange.getRequest().getHeaders().getFirst(HEADER))
                .map(clave -> new UsernamePasswordAuthenticationToken(null, clave));
    }

    private static ReactiveAuthenticationManager autenticador(RegistroApiKeys registro) {
        return autenticacion -> Mono.justOrEmpty(registro.validar(String.valueOf(autenticacion.getCredentials())))
                .<Authentication>map(c ->
                        new UsernamePasswordAuthenticationToken(c.id(), null, c.autoridades()))
                .switchIfEmpty(Mono.error(new BadCredentialsException("API key inválida")));
    }

    private static Mono<Void> problema(ServerWebExchange exchange, HttpStatus status, String titulo, String detalle) {
        var respuesta = exchange.getResponse();
        respuesta.setStatusCode(status);
        respuesta.getHeaders().setContentType(MediaType.APPLICATION_PROBLEM_JSON);
        if (status == HttpStatus.UNAUTHORIZED) {
            respuesta.getHeaders().set(HttpHeaders.WWW_AUTHENTICATE, "ApiKey header=\"" + HEADER + "\"");
        }
        String json = """
                {"type":"https://vidacruz.co/errores/%s","title":"%s","status":%d,"detail":"%s","instance":"%s"}"""
                .formatted(status == HttpStatus.UNAUTHORIZED ? "no-autenticado" : "sin-permiso", titulo,
                        status.value(), detalle, exchange.getRequest().getPath().value().replace("\"", ""));
        DataBuffer buffer = respuesta.bufferFactory().wrap(json.getBytes(StandardCharsets.UTF_8));
        return respuesta.writeWith(Mono.just(buffer));
    }
}
