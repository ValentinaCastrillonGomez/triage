package co.com.vidacruz.triage.model.reporte;

import co.com.vidacruz.triage.model.paciente.NivelTriaje;

import java.time.Instant;
import java.util.Map;

/**
 * Fila del reporte de operación (RF-05) para una hora.
 *
 * @param hora                  inicio de la hora (UTC)
 * @param totalRegistrados      pacientes registrados en esa hora
 * @param porNivel              conteo por nivel de triaje (todos los niveles presentes, con 0 si no hubo)
 * @param pacientesAtendidos    pacientes que ya entraron a consulta (base del promedio y del p95)
 * @param esperaPromedioMinutos promedio registro -> primera entrada a consulta; null si nadie entró a consulta
 * @param esperaP95Minutos      percentil 95 de esa espera; null si nadie entró a consulta
 */
public record ReporteOperacionHora(
        Instant hora,
        long totalRegistrados,
        Map<NivelTriaje, Long> porNivel,
        long pacientesAtendidos,
        Double esperaPromedioMinutos,
        Double esperaP95Minutos) {
}
