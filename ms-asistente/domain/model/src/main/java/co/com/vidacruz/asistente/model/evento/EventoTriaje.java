package co.com.vidacruz.asistente.model.evento;

import co.com.vidacruz.asistente.model.urgencias.NivelTriaje;

import java.time.Instant;
import java.time.format.DateTimeParseException;
import java.util.Map;
import java.util.UUID;

/** Evento de triaje recibido. Autosuficiente: trae el nivel, así no hay que consultar al servicio de triaje. */
public record EventoTriaje(
        UUID eventId,
        TipoEventoTriaje tipo,
        UUID pacienteId,
        Instant occurredAt,
        NivelTriaje nivel,
        Map<String, Object> data) {

    public EventoTriaje {
        data = data == null ? Map.of() : Map.copyOf(data);
    }

    public int entero(String campo, int porDefecto) {
        return data.get(campo) instanceof Number n ? n.intValue() : porDefecto;
    }

    public double decimal(String campo, double porDefecto) {
        return data.get(campo) instanceof Number n ? n.doubleValue() : porDefecto;
    }

    public Instant instante(String campo, Instant porDefecto) {
        Object v = data.get(campo);
        try {
            return v == null ? porDefecto : Instant.parse(v.toString());
        } catch (DateTimeParseException e) {
            return porDefecto;
        }
    }
}
