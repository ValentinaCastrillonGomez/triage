package co.com.vidacruz.triage.api.dto;

import co.com.vidacruz.triage.model.paciente.Paciente;

import java.time.Instant;
import java.util.UUID;

public record PacienteRegistradoResponse(UUID id, String nivel, int slaMinutos, String estado, Instant fechaRegistro) {

    public static PacienteRegistradoResponse de(Paciente p) {
        return new PacienteRegistradoResponse(p.id(), p.nivel().name(), p.slaMinutos(), p.estado().name(),
                p.fechaRegistro());
    }
}
