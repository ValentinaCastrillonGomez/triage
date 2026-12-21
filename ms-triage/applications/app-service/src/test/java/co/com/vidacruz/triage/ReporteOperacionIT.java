package co.com.vidacruz.triage;

import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.TestInstance;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.r2dbc.core.DatabaseClient;
import org.springframework.test.web.reactive.server.WebTestClient;

import java.time.Instant;
import java.util.UUID;

/**
 * RF-05 con datos sembrados en un rango aislado (2020-01-01) y valores esperados calculados a mano.
 *
 * <pre>
 * Hora 10:00  A CRITICO    10:05 -> consulta 10:15 (10 min)   [+ entrada duplicada 10:45, se ignora]
 *             B URGENTE    10:10 -> consulta 10:40 (30 min)
 *             C URGENTE    10:20 -> alta directa (sin consulta)
 *             D NO_URGENTE 10:50 -> consulta 11:50 (60 min)
 *   total 4, atendidos 3, promedio (10+30+60)/3 = 33.33
 *   p95 = percentile_cont sobre [10,30,60]: pos 0.95*2 = 1.9 -> 30 + 0.9*(60-30) = 57.00
 * Hora 11:00  E NO_URGENTE_2 11:30 -> sigue esperando
 *             F URGENTE_2    11:45 -> consulta 11:50 (5 min)
 *   total 2, atendidos 1, promedio 5.00, p95 5.00
 * Fuera de rango: 09:59 y 12:00 (hasta es exclusivo)
 * </pre>
 */
@DisplayName("RF-05 reporte de operación")
@TestInstance(TestInstance.Lifecycle.PER_CLASS)
class ReporteOperacionIT extends IntegracionBase {

    private static final String DIA = "2020-01-01T";

    @Autowired
    WebTestClient client;

    @Autowired
    DatabaseClient db;

    @BeforeAll
    void sembrar() {
        UUID a = paciente("CRITICO", "10:05");
        consulta(a, "10:15");
        consulta(a, "10:45");
        consulta(paciente("URGENTE", "10:10"), "10:40");
        paciente("URGENTE", "10:20");
        consulta(paciente("NO_URGENTE", "10:50"), "11:50");
        paciente("NO_URGENTE_2", "11:30");
        consulta(paciente("URGENTE_2", "11:45"), "11:50");
        paciente("CRITICO", "09:59");
        paciente("CRITICO", "12:00");
    }

    private UUID paciente(String nivel, String hora) {
        UUID id = UUID.randomUUID();
        Instant ts = Instant.parse(DIA + hora + ":00Z");
        db.sql("""
                        INSERT INTO pacientes (id, nombre_completo, edad, frecuencia_cardiaca, presion_sistolica,
                               presion_diastolica, spo2, temperatura, dolor, gcs, queja_principal, nivel, sla_minutos,
                               estado, fecha_registro, fecha_cambio_estado)
                        VALUES (:id, 'Sembrado', 40, 80, 120, 80, 98, 36.5, 0, 15, 'x', :nivel, 5,
                                'REGISTRADO', :ts, :ts)""")
                .bind("id", id).bind("nivel", nivel).bind("ts", ts).then().block();
        auditoria(id, null, "REGISTRADO", "REGISTRO", ts);
        return id;
    }

    private void consulta(UUID id, String hora) {
        auditoria(id, "REGISTRADO", "EN_CONSULTA", "ENTRADA_CONSULTA", Instant.parse(DIA + hora + ":00Z"));
    }

    private void auditoria(UUID id, String anterior, String nuevo, String tipo, Instant ts) {
        var spec = db.sql("""
                        INSERT INTO auditoria_clinica (paciente_id, ts, estado_anterior, estado_nuevo, tipo_evento)
                        VALUES (:id, :ts, :anterior, :nuevo, :tipo)""")
                .bind("id", id).bind("ts", ts).bind("nuevo", nuevo).bind("tipo", tipo);
        spec = anterior == null ? spec.bindNull("anterior", String.class) : spec.bind("anterior", anterior);
        spec.then().block();
    }

    @Test
    void agregaPorHoraConConteosPromedioYP95() {
        client.get().uri(u -> u.path("/triage/reportes/operacion")
                        .queryParam("desde", DIA + "10:00:00Z")
                        .queryParam("hasta", DIA + "12:00:00Z").build())
                .exchange()
                .expectStatus().isOk()
                .expectBody()
                .jsonPath("$.length()").isEqualTo(2)
                .jsonPath("$[0].hora").isEqualTo("2020-01-01T10:00:00Z")
                .jsonPath("$[0].totalRegistrados").isEqualTo(4)
                .jsonPath("$[0].porNivel.CRITICO").isEqualTo(1)
                .jsonPath("$[0].porNivel.URGENTE").isEqualTo(2)
                .jsonPath("$[0].porNivel.URGENTE_2").isEqualTo(0)
                .jsonPath("$[0].porNivel.NO_URGENTE").isEqualTo(1)
                .jsonPath("$[0].porNivel.NO_URGENTE_2").isEqualTo(0)
                .jsonPath("$[0].pacientesAtendidos").isEqualTo(3)
                .jsonPath("$[0].esperaPromedioMinutos").isEqualTo(33.33)
                .jsonPath("$[0].esperaP95Minutos").isEqualTo(57.0)
                .jsonPath("$[1].hora").isEqualTo("2020-01-01T11:00:00Z")
                .jsonPath("$[1].totalRegistrados").isEqualTo(2)
                .jsonPath("$[1].porNivel.NO_URGENTE_2").isEqualTo(1)
                .jsonPath("$[1].porNivel.URGENTE_2").isEqualTo(1)
                .jsonPath("$[1].pacientesAtendidos").isEqualTo(1)
                .jsonPath("$[1].esperaPromedioMinutos").isEqualTo(5.0)
                .jsonPath("$[1].esperaP95Minutos").isEqualTo(5.0);
    }

    @Test
    void aceptaFechasConZonaHorariaYLasConvierteAUtc() {
        client.get().uri(u -> u.path("/triage/reportes/operacion")
                        .queryParam("desde", "2020-01-01T05:00:00-05:00")
                        .queryParam("hasta", "2020-01-01T06:00:00-05:00").build())
                .exchange()
                .expectStatus().isOk()
                .expectBody()
                .jsonPath("$.length()").isEqualTo(1)
                .jsonPath("$[0].totalRegistrados").isEqualTo(4);
    }

    @Test
    void horaSinAtendidosDevuelvePromedioYP95Nulos() {
        client.get().uri(u -> u.path("/triage/reportes/operacion")
                        .queryParam("desde", DIA + "12:00:00")
                        .queryParam("hasta", DIA + "13:00:00").build())
                .exchange()
                .expectStatus().isOk()
                .expectBody()
                .jsonPath("$[0].totalRegistrados").isEqualTo(1)
                .jsonPath("$[0].pacientesAtendidos").isEqualTo(0)
                .jsonPath("$[0].esperaPromedioMinutos").isEmpty()
                .jsonPath("$[0].esperaP95Minutos").isEmpty();
    }

    @Test
    void fechaInvalidaEs400() {
        client.get().uri("/triage/reportes/operacion?desde=ayer&hasta=2020-01-02").exchange()
                .expectStatus().isBadRequest()
                .expectBody().jsonPath("$.errores[0].campo").isEqualTo("desde");
    }

    @Test
    void rangoInvertidoEs400() {
        client.get().uri("/triage/reportes/operacion?desde=2020-01-02&hasta=2020-01-01").exchange()
                .expectStatus().isBadRequest()
                .expectBody().jsonPath("$.errores[0].campo").isEqualTo("hasta");
    }
}
