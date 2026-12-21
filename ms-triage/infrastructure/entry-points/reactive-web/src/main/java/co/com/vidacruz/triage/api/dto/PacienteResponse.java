package co.com.vidacruz.triage.api.dto;

import co.com.vidacruz.triage.model.paciente.Paciente;
import co.com.vidacruz.triage.model.paciente.SignosVitales;

import java.time.Instant;
import java.util.UUID;

public record PacienteResponse(
        UUID id,
        String nombreCompleto,
        int edad,
        SignosVitales signosVitales,
        String quejaPrincipal,
        String nivel,
        int slaMinutos,
        String estado,
        Instant fechaRegistro,
        Flags flags,
        double tiempoEnEstadoActualMinutos) {

    public record Flags(boolean escalado, Instant fechaEscalamiento) {
    }

    public static PacienteResponse de(Paciente p, Instant ahora) {
        return new PacienteResponse(p.id(), p.nombreCompleto(), p.edad(), p.signosVitales(), p.quejaPrincipal(),
                p.nivel().name(), p.slaMinutos(), p.estado().name(), p.fechaRegistro(),
                new Flags(p.escalado(), p.fechaEscalamiento()),
                p.minutosEnEstadoActual(ahora));
    }
}
