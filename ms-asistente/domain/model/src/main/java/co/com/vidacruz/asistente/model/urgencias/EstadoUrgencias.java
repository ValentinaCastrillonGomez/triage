package co.com.vidacruz.asistente.model.urgencias;

import java.time.Instant;
import java.util.Map;

/**
 * Vista (RF-04 B) de pacientes activos (no dados de alta) por nivel, reconstruida desde los eventos.
 *
 * @param actualizadoEn momento del último evento procesado (null si aún no se ha procesado ninguno)
 */
public record EstadoUrgencias(Map<NivelTriaje, Long> activosPorNivel, long totalActivos, Instant actualizadoEn) {
}
