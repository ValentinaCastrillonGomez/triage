package co.com.vidacruz.asistente.kafka;

import co.com.vidacruz.asistente.model.evento.EventoTriaje;
import co.com.vidacruz.asistente.model.evento.TipoEventoTriaje;
import co.com.vidacruz.asistente.model.urgencias.NivelTriaje;
import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;

import java.time.DateTimeException;
import java.time.Instant;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;

/**
 * Traduce el sobre JSON de {@code triaje.eventos} al modelo de dominio.
 * <ul>
 *   <li>Mensaje mal formado -> {@link EventoInvalidoException} (va a la DLQ).</li>
 *   <li>{@code eventType} desconocido -> vacío (compatibilidad hacia adelante: se ignora).</li>
 * </ul>
 */
@Component
@RequiredArgsConstructor
public class LectorEventos {

    private static final TypeReference<Map<String, Object>> MAPA = new TypeReference<>() {
    };

    private final ObjectMapper objectMapper;

    public Optional<EventoTriaje> leer(String json) {
        JsonNode raiz;
        try {
            raiz = objectMapper.readTree(json);
        } catch (JsonProcessingException e) {
            throw new EventoInvalidoException("JSON inválido: " + e.getMessage());
        }
        if (raiz == null || !raiz.isObject()) {
            throw new EventoInvalidoException("El mensaje no es un objeto JSON");
        }
        Optional<TipoEventoTriaje> tipo = TipoEventoTriaje.desdeCodigo(texto(raiz, "eventType"));
        if (tipo.isEmpty()) {
            return Optional.empty();
        }
        try {
            JsonNode data = raiz.path("data");
            Map<String, Object> datos = data.isObject() ? objectMapper.convertValue(data, MAPA) : Map.of();
            return Optional.of(new EventoTriaje(
                    UUID.fromString(texto(raiz, "eventId")),
                    tipo.get(),
                    UUID.fromString(texto(raiz, "pacienteId")),
                    Instant.parse(texto(raiz, "occurredAt")),
                    NivelTriaje.valueOf(texto(data, "nivel")),
                    datos));
        } catch (IllegalArgumentException | DateTimeException e) {
            throw new EventoInvalidoException("Campo inválido en el evento: " + e.getMessage());
        }
    }

    private static String texto(JsonNode nodo, String campo) {
        JsonNode valor = nodo.get(campo);
        if (valor == null || valor.isNull() || valor.asText().isBlank()) {
            throw new EventoInvalidoException("Falta el campo '" + campo + "'");
        }
        return valor.asText();
    }

    public static class EventoInvalidoException extends RuntimeException {
        public EventoInvalidoException(String mensaje) {
            super(mensaje);
        }
    }
}
