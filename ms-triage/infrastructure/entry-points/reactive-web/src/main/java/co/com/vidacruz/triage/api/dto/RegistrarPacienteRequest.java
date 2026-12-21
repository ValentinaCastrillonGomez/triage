package co.com.vidacruz.triage.api.dto;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;

/**
 * Cuerpo de {@code POST /triage/pacientes}. Aquí solo se valida la presencia de los campos;
 * los rangos clínicos son reglas de dominio ({@code NuevoPaciente#validar}).
 */
public record RegistrarPacienteRequest(
        @NotBlank(message = "es obligatorio") String nombreCompleto,
        @NotNull(message = "es obligatoria") Integer edad,
        @NotNull(message = "es obligatoria") Integer frecuenciaCardiaca,
        @NotNull(message = "es obligatoria") Integer presionSistolica,
        @NotNull(message = "es obligatoria") Integer presionDiastolica,
        @NotNull(message = "es obligatoria") Integer spo2,
        @NotNull(message = "es obligatoria") Double temperatura,
        @NotNull(message = "es obligatorio") Integer dolor,
        @NotNull(message = "es obligatorio") Integer gcs,
        @NotBlank(message = "es obligatoria") String quejaPrincipal) {
}
