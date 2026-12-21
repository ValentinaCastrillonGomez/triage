package co.com.vidacruz.triage.model.paciente;

import co.com.vidacruz.triage.model.exceptions.DatosInvalidosException;
import co.com.vidacruz.triage.model.exceptions.ErrorCampo;
import lombok.Builder;

import java.util.ArrayList;
import java.util.List;

/**
 * Datos de entrada para registrar un paciente (RF-01) con sus reglas de validación de rangos.
 */
@Builder(toBuilder = true)
public record NuevoPaciente(
        String nombreCompleto,
        int edad,
        SignosVitales signosVitales,
        String quejaPrincipal) {

    public static final int QUEJA_MAX = 500;

    /**
     * Valida todos los campos y reporta todos los errores a la vez.
     *
     * @throws DatosInvalidosException si algún campo está fuera de rango
     */
    public void validar() {
        List<ErrorCampo> errores = new ArrayList<>();
        String nombre = nombreCompleto == null ? "" : nombreCompleto.trim();
        if (nombre.length() < 3 || nombre.length() > 100) {
            errores.add(new ErrorCampo("nombreCompleto", "debe tener entre 3 y 100 caracteres"));
        }
        rango(errores, "edad", edad, 0, 120, "años");
        if (quejaPrincipal == null || quejaPrincipal.isBlank()) {
            errores.add(new ErrorCampo("quejaPrincipal", "es obligatoria"));
        } else if (quejaPrincipal.length() > QUEJA_MAX) {
            errores.add(new ErrorCampo("quejaPrincipal", "debe tener máximo " + QUEJA_MAX + " caracteres"));
        }
        if (signosVitales == null) {
            errores.add(new ErrorCampo("signosVitales", "son obligatorios"));
        } else {
            validarSignos(errores, signosVitales);
        }
        if (!errores.isEmpty()) {
            throw new DatosInvalidosException(errores);
        }
    }

    private static void validarSignos(List<ErrorCampo> errores, SignosVitales s) {
        rango(errores, "frecuenciaCardiaca", s.frecuenciaCardiaca(), 20, 250, "bpm");
        rango(errores, "presionSistolica", s.presionSistolica(), 60, 260, "mmHg");
        rango(errores, "presionDiastolica", s.presionDiastolica(), 30, 160, "mmHg");
        if (s.presionDiastolica() >= s.presionSistolica()) {
            errores.add(new ErrorCampo("presionDiastolica",
                    "debe ser menor que la presión sistólica (recibido: %d/%d)"
                            .formatted(s.presionSistolica(), s.presionDiastolica())));
        }
        rango(errores, "spo2", s.spo2(), 70, 100, "%");
        if (Double.isNaN(s.temperatura()) || s.temperatura() < 34.0 || s.temperatura() > 42.0) {
            errores.add(new ErrorCampo("temperatura",
                    "debe estar entre 34.0 y 42.0 °C (recibido: %s)".formatted(s.temperatura())));
        }
        rango(errores, "dolor", s.dolor(), 0, 10, "");
        rango(errores, "gcs", s.gcs(), 3, 15, "");
    }

    private static void rango(List<ErrorCampo> errores, String campo, int valor, int min, int max, String unidad) {
        if (valor < min || valor > max) {
            String sufijo = unidad.isEmpty() ? "" : " " + unidad;
            errores.add(new ErrorCampo(campo,
                    "debe estar entre %d y %d%s (recibido: %d)".formatted(min, max, sufijo, valor)));
        }
    }
}
