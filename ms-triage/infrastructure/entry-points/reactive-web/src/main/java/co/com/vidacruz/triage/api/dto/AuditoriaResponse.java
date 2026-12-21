package co.com.vidacruz.triage.api.dto;

import co.com.vidacruz.triage.model.auditoria.EntradaAuditoria;

import java.time.Instant;
import java.util.UUID;

public record AuditoriaResponse(Long id, UUID pacienteId, Instant timestamp, String estadoAnterior,
                                String estadoNuevo, String tipoEvento) {

    public static AuditoriaResponse de(EntradaAuditoria e) {
        return new AuditoriaResponse(e.id(), e.pacienteId(), e.timestamp(),
                e.estadoAnterior() == null ? null : e.estadoAnterior().name(),
                e.estadoNuevo().name(), e.tipoEvento().name());
    }
}
