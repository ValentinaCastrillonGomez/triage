package co.com.vidacruz.triage.r2dbc;

import co.com.vidacruz.triage.model.gateways.PacienteRepository;
import co.com.vidacruz.triage.model.paciente.EstadoClinico;
import co.com.vidacruz.triage.model.paciente.NivelTriaje;
import co.com.vidacruz.triage.model.paciente.Paciente;
import co.com.vidacruz.triage.model.paciente.SignosVitales;
import io.r2dbc.spi.Readable;
import lombok.RequiredArgsConstructor;
import org.springframework.r2dbc.core.DatabaseClient;
import org.springframework.stereotype.Repository;
import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.UUID;

@Repository
@RequiredArgsConstructor
public class PacienteR2dbcAdapter implements PacienteRepository {

    static final String COLUMNAS = """
            id, nombre_completo, edad, frecuencia_cardiaca, presion_sistolica, presion_diastolica, spo2,
            temperatura, dolor, gcs, queja_principal, nivel, sla_minutos, estado, fecha_registro,
            fecha_cambio_estado, escalado, fecha_escalamiento""";

    private final DatabaseClient db;

    @Override
    public Mono<Paciente> guardar(Paciente p) {
        SignosVitales s = p.signosVitales();
        return db.sql("""
                        INSERT INTO pacientes (%s)
                        VALUES (:id, :nombre, :edad, :fc, :sistolica, :diastolica, :spo2, :temperatura, :dolor, :gcs,
                                :queja, :nivel, :sla, :estado, :fechaRegistro, :fechaCambioEstado, false, NULL)
                        RETURNING %s""".formatted(COLUMNAS, COLUMNAS))
                .bind("id", p.id())
                .bind("nombre", p.nombreCompleto())
                .bind("edad", p.edad())
                .bind("fc", s.frecuenciaCardiaca())
                .bind("sistolica", s.presionSistolica())
                .bind("diastolica", s.presionDiastolica())
                .bind("spo2", s.spo2())
                .bind("temperatura", BigDecimal.valueOf(s.temperatura()))
                .bind("dolor", s.dolor())
                .bind("gcs", s.gcs())
                .bind("queja", p.quejaPrincipal())
                .bind("nivel", p.nivel().name())
                .bind("sla", p.slaMinutos())
                .bind("estado", p.estado().name())
                .bind("fechaRegistro", p.fechaRegistro())
                .bind("fechaCambioEstado", p.fechaCambioEstado())
                .map(PacienteR2dbcAdapter::mapear)
                .one();
    }

    @Override
    public Mono<Paciente> buscarPorId(UUID id) {
        return db.sql("SELECT %s FROM pacientes WHERE id = :id".formatted(COLUMNAS))
                .bind("id", id)
                .map(PacienteR2dbcAdapter::mapear)
                .one();
    }

    @Override
    public Mono<Paciente> cambiarEstado(UUID id, EstadoClinico esperado, EstadoClinico nuevo, Instant momento) {
        return db.sql("""
                        UPDATE pacientes
                           SET estado = :nuevo, fecha_cambio_estado = :momento
                         WHERE id = :id AND estado = :esperado
                        RETURNING %s""".formatted(COLUMNAS))
                .bind("id", id)
                .bind("esperado", esperado.name())
                .bind("nuevo", nuevo.name())
                .bind("momento", momento)
                .map(PacienteR2dbcAdapter::mapear)
                .one();
    }

    /**
     * UPDATE atómico e idempotente: la subconsulta toma candidatos con {@code FOR UPDATE SKIP LOCKED}
     * (dos réplicas nunca toman la misma fila) y el WHERE externo vuelve a exigir {@code escalado = false}
     * y {@code estado = 'REGISTRADO'}, de modo que un paciente se escala una sola vez y nunca si ya entró a consulta.
     */
    @Override
    public Flux<Paciente> escalarVencidos(Instant ahora, double factorSla, int lote) {
        return db.sql("""
                        UPDATE pacientes p
                           SET escalado = TRUE, fecha_escalamiento = :ahora
                         WHERE p.id IN (
                                SELECT c.id
                                  FROM pacientes c
                                 WHERE c.estado = 'REGISTRADO'
                                   AND c.escalado = FALSE
                                   AND c.fecha_registro + make_interval(secs => c.sla_minutos * 60 * :factor) < :ahora
                                 ORDER BY c.fecha_registro
                                 LIMIT :lote
                                   FOR UPDATE SKIP LOCKED)
                           AND p.estado = 'REGISTRADO'
                           AND p.escalado = FALSE
                        RETURNING %s""".formatted(COLUMNAS))
                .bind("ahora", ahora)
                .bind("factor", factorSla)
                .bind("lote", lote)
                .map(PacienteR2dbcAdapter::mapear)
                .all();
    }

    static Paciente mapear(Readable row) {
        return Paciente.builder()
                .id(row.get("id", UUID.class))
                .nombreCompleto(row.get("nombre_completo", String.class))
                .edad(entero(row, "edad"))
                .signosVitales(SignosVitales.builder()
                        .frecuenciaCardiaca(entero(row, "frecuencia_cardiaca"))
                        .presionSistolica(entero(row, "presion_sistolica"))
                        .presionDiastolica(entero(row, "presion_diastolica"))
                        .spo2(entero(row, "spo2"))
                        .temperatura(row.get("temperatura", BigDecimal.class).doubleValue())
                        .dolor(entero(row, "dolor"))
                        .gcs(entero(row, "gcs"))
                        .build())
                .quejaPrincipal(row.get("queja_principal", String.class))
                .nivel(NivelTriaje.valueOf(row.get("nivel", String.class)))
                .slaMinutos(entero(row, "sla_minutos"))
                .estado(EstadoClinico.valueOf(row.get("estado", String.class)))
                .fechaRegistro(row.get("fecha_registro", Instant.class))
                .fechaCambioEstado(row.get("fecha_cambio_estado", Instant.class))
                .escalado(Boolean.TRUE.equals(row.get("escalado", Boolean.class)))
                .fechaEscalamiento(row.get("fecha_escalamiento", Instant.class))
                .build();
    }

    private static int entero(Readable row, String columna) {
        return row.get(columna, Integer.class);
    }
}
