package co.com.vidacruz.triage.model.paciente;

import lombok.Builder;

/**
 * Signos vitales tomados en recepción. Los rangos se validan en {@link NuevoPaciente#validar()}.
 */
@Builder
public record SignosVitales(
        int frecuenciaCardiaca,
        int presionSistolica,
        int presionDiastolica,
        int spo2,
        double temperatura,
        int dolor,
        int gcs) {
}
