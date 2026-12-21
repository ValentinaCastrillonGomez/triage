package co.com.vidacruz.triage.model.evento;

import co.com.vidacruz.triage.model.paciente.EstadoClinico;
import co.com.vidacruz.triage.model.paciente.Paciente;

import java.time.Duration;
import java.time.Instant;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.UUID;

/**
 * Evento de dominio de triaje. Su serialización (sobre JSON) la decide el adaptador.
 * Todos los eventos incluyen el nivel para que los consumidores sean autosuficientes.
 */
public record EventoTriaje(
        UUID eventId,
        TipoEventoTriaje tipo,
        Instant occurredAt,
        UUID pacienteId,
        Map<String, Object> data) {

    public static final int VERSION = 1;

    public EventoTriaje {
        data = Collections.unmodifiableMap(new LinkedHashMap<>(data));
    }

    public static EventoTriaje registrado(Paciente p) {
        Map<String, Object> data = new LinkedHashMap<>();
        data.put("nivel", p.nivel().name());
        data.put("slaMinutos", p.slaMinutos());
        data.put("estado", p.estado().name());
        data.put("fechaRegistro", p.fechaRegistro().toString());
        return new EventoTriaje(UUID.randomUUID(), TipoEventoTriaje.PACIENTE_REGISTRADO,
                p.fechaRegistro(), p.id(), data);
    }

    public static EventoTriaje cambioEstado(Paciente actualizado, EstadoClinico anterior, Instant ts) {
        TipoEventoTriaje tipo = switch (actualizado.estado()) {
            case EN_CONSULTA -> TipoEventoTriaje.PACIENTE_EN_CONSULTA;
            case ALTA -> TipoEventoTriaje.PACIENTE_ALTA;
            case REGISTRADO -> throw new IllegalStateException("No existe transición hacia REGISTRADO");
        };
        Map<String, Object> data = new LinkedHashMap<>();
        data.put("nivel", actualizado.nivel().name());
        data.put("estadoAnterior", anterior.name());
        data.put("estado", actualizado.estado().name());
        data.put("escalado", actualizado.escalado());
        return new EventoTriaje(UUID.randomUUID(), tipo, ts, actualizado.id(), data);
    }

    public static EventoTriaje escalado(Paciente p) {
        double minutosEsperando = Math.round(
                Duration.between(p.fechaRegistro(), p.fechaEscalamiento()).toMillis() / 6_000.0) / 10.0;
        Map<String, Object> data = new LinkedHashMap<>();
        data.put("nivel", p.nivel().name());
        data.put("slaMinutos", p.slaMinutos());
        data.put("fechaRegistro", p.fechaRegistro().toString());
        data.put("fechaEscalamiento", p.fechaEscalamiento().toString());
        data.put("minutosEsperando", minutosEsperando);
        return new EventoTriaje(UUID.randomUUID(), TipoEventoTriaje.PACIENTE_ESCALADO,
                p.fechaEscalamiento(), p.id(), data);
    }
}
