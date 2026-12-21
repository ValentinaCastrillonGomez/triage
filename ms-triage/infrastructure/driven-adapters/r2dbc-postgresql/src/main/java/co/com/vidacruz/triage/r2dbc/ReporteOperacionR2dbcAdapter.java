package co.com.vidacruz.triage.r2dbc;

import co.com.vidacruz.triage.model.gateways.ReporteOperacionRepository;
import co.com.vidacruz.triage.model.paciente.NivelTriaje;
import co.com.vidacruz.triage.model.reporte.ReporteOperacionHora;
import io.r2dbc.spi.Readable;
import lombok.RequiredArgsConstructor;
import org.springframework.r2dbc.core.DatabaseClient;
import org.springframework.stereotype.Repository;
import reactor.core.publisher.Flux;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.EnumMap;
import java.util.Locale;
import java.util.Map;

/**
 * RF-05 resuelto íntegramente en PostgreSQL, sin iterar registros en memoria:
 * <ol>
 *   <li>{@code registrados}: pacientes del rango con su hora (date_trunc en UTC).</li>
 *   <li>{@code entradas}: entradas a consulta numeradas por paciente con {@code ROW_NUMBER() OVER (PARTITION BY ...)}
 *       para quedarse con la <b>primera</b>.</li>
 *   <li>{@code esperas}: minutos de espera registro -> primera consulta (NULL si no ha entrado).</li>
 *   <li>Agregado final por hora: {@code COUNT(*) FILTER (WHERE nivel = ...)}, {@code AVG} y
 *       {@code percentile_cont(0.95) WITHIN GROUP} (ambos ignoran los NULL).</li>
 * </ol>
 */
@Repository
@RequiredArgsConstructor
public class ReporteOperacionR2dbcAdapter implements ReporteOperacionRepository {

    static final String SQL = """
            WITH registrados AS (
                SELECT p.id,
                       p.nivel,
                       p.fecha_registro,
                       date_trunc('hour', p.fecha_registro, 'UTC') AS hora
                  FROM pacientes p
                 WHERE p.fecha_registro >= :desde
                   AND p.fecha_registro <  :hasta
            ),
            entradas AS (
                SELECT a.paciente_id,
                       a.ts,
                       ROW_NUMBER() OVER (PARTITION BY a.paciente_id ORDER BY a.ts, a.id) AS orden
                  FROM auditoria_clinica a
                  JOIN registrados r ON r.id = a.paciente_id
                 WHERE a.tipo_evento = 'ENTRADA_CONSULTA'
            ),
            esperas AS (
                SELECT r.hora,
                       r.nivel,
                       EXTRACT(EPOCH FROM (e.ts - r.fecha_registro)) / 60.0 AS espera_minutos
                  FROM registrados r
                  LEFT JOIN entradas e ON e.paciente_id = r.id AND e.orden = 1
            )
            SELECT hora,
                   COUNT(*)                                          AS total,
                   COUNT(*) FILTER (WHERE nivel = 'CRITICO')         AS critico,
                   COUNT(*) FILTER (WHERE nivel = 'URGENTE')         AS urgente,
                   COUNT(*) FILTER (WHERE nivel = 'URGENTE_2')       AS urgente_2,
                   COUNT(*) FILTER (WHERE nivel = 'NO_URGENTE')      AS no_urgente,
                   COUNT(*) FILTER (WHERE nivel = 'NO_URGENTE_2')    AS no_urgente_2,
                   COUNT(espera_minutos)                             AS atendidos,
                   ROUND(AVG(espera_minutos)::numeric, 2)            AS espera_promedio,
                   ROUND((percentile_cont(0.95) WITHIN GROUP (ORDER BY espera_minutos))::numeric, 2) AS espera_p95
              FROM esperas
             GROUP BY hora
             ORDER BY hora""";

    private final DatabaseClient db;

    @Override
    public Flux<ReporteOperacionHora> porHora(Instant desde, Instant hasta) {
        return db.sql(SQL)
                .bind("desde", desde)
                .bind("hasta", hasta)
                .map(ReporteOperacionR2dbcAdapter::mapear)
                .all();
    }

    private static ReporteOperacionHora mapear(Readable row) {
        Map<NivelTriaje, Long> porNivel = new EnumMap<>(NivelTriaje.class);
        for (NivelTriaje nivel : NivelTriaje.values()) {
            porNivel.put(nivel, row.get(nivel.name().toLowerCase(Locale.ROOT), Long.class));
        }
        return new ReporteOperacionHora(
                row.get("hora", Instant.class),
                row.get("total", Long.class),
                porNivel,
                row.get("atendidos", Long.class),
                decimal(row, "espera_promedio"),
                decimal(row, "espera_p95"));
    }

    private static Double decimal(Readable row, String columna) {
        BigDecimal valor = row.get(columna, BigDecimal.class);
        return valor == null ? null : valor.doubleValue();
    }
}
