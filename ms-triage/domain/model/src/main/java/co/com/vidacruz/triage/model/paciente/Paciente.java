package co.com.vidacruz.triage.model.paciente;

import lombok.Builder;

import java.time.Duration;
import java.time.Instant;
import java.util.UUID;

/**
 * Paciente en la sala de urgencias. Inmutable: los cambios producen una nueva instancia.
 */
@Builder(toBuilder = true)
public record Paciente(
        UUID id,
        String nombreCompleto,
        int edad,
        SignosVitales signosVitales,
        String quejaPrincipal,
        NivelTriaje nivel,
        int slaMinutos,
        EstadoClinico estado,
        Instant fechaRegistro,
        Instant fechaCambioEstado,
        boolean escalado,
        Instant fechaEscalamiento) {

    /** Minutos (con un decimal) que el paciente lleva en su estado actual. */
    public double minutosEnEstadoActual(Instant ahora) {
        long millis = Math.max(0, Duration.between(fechaCambioEstado, ahora).toMillis());
        return Math.round(millis / 6_000.0) / 10.0;
    }
}
