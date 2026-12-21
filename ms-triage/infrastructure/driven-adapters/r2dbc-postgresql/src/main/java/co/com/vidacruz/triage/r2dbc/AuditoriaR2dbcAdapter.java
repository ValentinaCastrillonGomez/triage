package co.com.vidacruz.triage.r2dbc;

import co.com.vidacruz.triage.model.auditoria.EntradaAuditoria;
import co.com.vidacruz.triage.model.auditoria.TipoEventoClinico;
import co.com.vidacruz.triage.model.gateways.AuditoriaRepository;
import co.com.vidacruz.triage.model.paciente.EstadoClinico;
import io.r2dbc.spi.Readable;
import lombok.RequiredArgsConstructor;
import org.springframework.r2dbc.core.DatabaseClient;
import org.springframework.stereotype.Repository;
import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;

import java.time.Instant;
import java.util.UUID;

@Repository
@RequiredArgsConstructor
public class AuditoriaR2dbcAdapter implements AuditoriaRepository {

    private final DatabaseClient db;

    @Override
    public Mono<EntradaAuditoria> registrar(EntradaAuditoria e) {
        DatabaseClient.GenericExecuteSpec spec = db.sql("""
                        INSERT INTO auditoria_clinica (paciente_id, ts, estado_anterior, estado_nuevo, tipo_evento)
                        VALUES (:pacienteId, :ts, :anterior, :nuevo, :tipo)
                        RETURNING id, paciente_id, ts, estado_anterior, estado_nuevo, tipo_evento""")
                .bind("pacienteId", e.pacienteId())
                .bind("ts", e.timestamp())
                .bind("nuevo", e.estadoNuevo().name())
                .bind("tipo", e.tipoEvento().name());
        spec = e.estadoAnterior() == null
                ? spec.bindNull("anterior", String.class)
                : spec.bind("anterior", e.estadoAnterior().name());
        return spec.map(AuditoriaR2dbcAdapter::mapear).one();
    }

    @Override
    public Flux<EntradaAuditoria> listarPorPaciente(UUID pacienteId) {
        return db.sql("""
                        SELECT id, paciente_id, ts, estado_anterior, estado_nuevo, tipo_evento
                          FROM auditoria_clinica
                         WHERE paciente_id = :pacienteId
                         ORDER BY ts, id""")
                .bind("pacienteId", pacienteId)
                .map(AuditoriaR2dbcAdapter::mapear)
                .all();
    }

    private static EntradaAuditoria mapear(Readable row) {
        String anterior = row.get("estado_anterior", String.class);
        return new EntradaAuditoria(
                row.get("id", Long.class),
                row.get("paciente_id", UUID.class),
                row.get("ts", Instant.class),
                anterior == null ? null : EstadoClinico.valueOf(anterior),
                EstadoClinico.valueOf(row.get("estado_nuevo", String.class)),
                TipoEventoClinico.valueOf(row.get("tipo_evento", String.class)));
    }
}
