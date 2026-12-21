package co.com.vidacruz.triage.api.dto;

import jakarta.validation.constraints.NotBlank;

public record CambiarEstadoRequest(@NotBlank(message = "es obligatorio") String estado) {
}
