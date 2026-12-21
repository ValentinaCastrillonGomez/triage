package co.com.vidacruz.asistente.api.seguridad;

import lombok.extern.slf4j.Slf4j;
import org.springframework.security.core.GrantedAuthority;
import org.springframework.security.core.authority.SimpleGrantedAuthority;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.HexFormat;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.stream.Collectors;

/**
 * Claves de API válidas, cargadas desde una variable de entorno con el formato
 * {@code clave1:ROL1,clave2:ROL2}. En memoria solo se guarda el hash SHA-256 de cada clave, y la
 * comparación es en tiempo constante. Admite varias claves por rol para rotarlas sin downtime.
 */
@Slf4j
public final class RegistroApiKeys {

    public static final Set<String> ROLES = Set.of("ENFERMERIA", "MEDICO", "ADMIN");
    static final int LONGITUD_MINIMA = 8;

    /** @param id identificador no secreto de la clave (para logs), derivado de su hash */
    public record ClaveRegistrada(String id, byte[] hash, List<GrantedAuthority> autoridades) {
    }

    private final List<ClaveRegistrada> claves;

    public RegistroApiKeys(String configuracion) {
        this.claves = parsear(configuracion);
        if (claves.isEmpty()) {
            log.warn("No hay API keys configuradas: todas las rutas protegidas responderán 401");
        } else {
            log.info("API keys cargadas: {}", claves.stream()
                    .map(c -> c.id() + c.autoridades()).collect(Collectors.joining(", ")));
        }
    }

    public Optional<ClaveRegistrada> validar(String claveRecibida) {
        if (claveRecibida == null || claveRecibida.isBlank()) {
            return Optional.empty();
        }
        byte[] hash = sha256(claveRecibida.trim());
        ClaveRegistrada encontrada = null;
        for (ClaveRegistrada c : claves) {
            // Se recorren todas las claves para no filtrar información por tiempo de respuesta
            if (MessageDigest.isEqual(c.hash(), hash)) {
                encontrada = c;
            }
        }
        return Optional.ofNullable(encontrada);
    }

    private static List<ClaveRegistrada> parsear(String configuracion) {
        if (configuracion == null || configuracion.isBlank()) {
            return List.of();
        }
        Map<String, ClaveRegistrada> porHash = new LinkedHashMap<>();
        for (String entrada : configuracion.split(",")) {
            String e = entrada.trim();
            int separador = e.lastIndexOf(':');
            if (e.isEmpty()) {
                continue;
            }
            if (separador <= 0) {
                throw new IllegalArgumentException("API key sin rol (formato esperado clave:ROL)");
            }
            String clave = e.substring(0, separador).trim();
            String rol = e.substring(separador + 1).trim().toUpperCase(Locale.ROOT);
            if (!ROLES.contains(rol)) {
                throw new IllegalArgumentException("Rol desconocido '" + rol + "'; válidos: " + ROLES);
            }
            if (clave.length() < LONGITUD_MINIMA) {
                throw new IllegalArgumentException("Las API keys deben tener al menos " + LONGITUD_MINIMA + " caracteres");
            }
            byte[] hash = sha256(clave);
            String id = "key-" + HexFormat.of().formatHex(hash).substring(0, 8);
            porHash.put(id, new ClaveRegistrada(id, hash, List.of(new SimpleGrantedAuthority("ROLE_" + rol))));
        }
        return List.copyOf(porHash.values());
    }

    static byte[] sha256(String valor) {
        try {
            return MessageDigest.getInstance("SHA-256").digest(valor.getBytes(StandardCharsets.UTF_8));
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException(e);
        }
    }
}
