package co.com.vidacruz.triage.model.auditoria;

import co.com.vidacruz.triage.model.paciente.EstadoClinico;
import co.com.vidacruz.triage.model.paciente.Paciente;

import java.time.Instant;
import java.util.UUID;

/**
 * Entrada inmutable de la auditoría clínica (RN-04).
 *
 * @param id identificador asignado por la persistencia (null antes de guardar)
 */
public record EntradaAuditoria(
        Long id,
        UUID pacienteId,
        Instant timestamp,
        EstadoClinico estadoAnterior,
        EstadoClinico estadoNuevo,
        TipoEventoClinico tipoEvento) {

    public static EntradaAuditoria registro(Paciente paciente) {
        return new EntradaAuditoria(null, paciente.id(), paciente.fechaRegistro(),
                null, paciente.estado(), TipoEventoClinico.REGISTRO);
    }

    public static EntradaAuditoria cambioEstado(Paciente actualizado, EstadoClinico anterior, Instant ts) {
        TipoEventoClinico tipo = switch (actualizado.estado()) {
            case EN_CONSULTA -> TipoEventoClinico.ENTRADA_CONSULTA;
            case ALTA -> TipoEventoClinico.ALTA;
            case REGISTRADO -> throw new IllegalStateException("No existe transición hacia REGISTRADO");
        };
        return new EntradaAuditoria(null, actualizado.id(), ts, anterior, actualizado.estado(), tipo);
    }

    public static EntradaAuditoria escalamiento(Paciente escalado) {
        return new EntradaAuditoria(null, escalado.id(), escalado.fechaEscalamiento(),
                escalado.estado(), escalado.estado(), TipoEventoClinico.ESCALAMIENTO);
    }
}
