package co.com.vidacruz.asistente.model.alerta;

import co.com.vidacruz.asistente.model.evento.EventoTriaje;
import co.com.vidacruz.asistente.model.urgencias.NivelTriaje;

import java.time.Instant;
import java.util.Locale;
import java.util.UUID;

/**
 * Alerta al equipo médico por un paciente escalado (RF-06). No incluye el nombre del paciente
 * para no enviar datos sensibles a canales externos.
 */
public record AlertaEscalamiento(
        UUID eventId,
        UUID pacienteId,
        NivelTriaje nivel,
        int slaMinutos,
        double minutosEsperando,
        Instant fechaEscalamiento,
        String mensaje) {

    public static AlertaEscalamiento desde(EventoTriaje evento) {
        int sla = evento.entero("slaMinutos", 0);
        double esperando = evento.decimal("minutosEsperando", 0);
        Instant fecha = evento.instante("fechaEscalamiento", evento.occurredAt());
        String mensaje = String.format(Locale.ROOT, "ALERTA: paciente %s esperando %.1f min (SLA %d min). ID %s",
                evento.nivel(), esperando, sla, evento.pacienteId());
        return new AlertaEscalamiento(evento.eventId(), evento.pacienteId(), evento.nivel(), sla, esperando, fecha,
                mensaje);
    }
}
