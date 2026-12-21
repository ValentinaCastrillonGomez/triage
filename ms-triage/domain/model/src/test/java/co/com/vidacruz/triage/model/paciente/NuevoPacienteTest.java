package co.com.vidacruz.triage.model.paciente;

import co.com.vidacruz.triage.model.exceptions.DatosInvalidosException;
import co.com.vidacruz.triage.model.exceptions.ErrorCampo;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

import java.util.function.UnaryOperator;

import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class NuevoPacienteTest {

    private static NuevoPaciente paciente(UnaryOperator<SignosVitales.SignosVitalesBuilder> ajuste) {
        SignosVitales.SignosVitalesBuilder s = SignosVitales.builder()
                .frecuenciaCardiaca(72).presionSistolica(120).presionDiastolica(80)
                .spo2(98).temperatura(36.5).dolor(0).gcs(15);
        return NuevoPaciente.builder().nombreCompleto("Ana Gómez").edad(30)
                .quejaPrincipal("Dolor de cabeza").signosVitales(ajuste.apply(s).build()).build();
    }

    @Test
    void pacienteValidoNoLanzaError() {
        assertThatCode(() -> paciente(s -> s).validar()).doesNotThrowAnyException();
    }

    @ParameterizedTest(name = "{0}={1} es inválido")
    @CsvSource({
            "frecuenciaCardiaca,19", "frecuenciaCardiaca,251",
            "presionSistolica,59", "presionSistolica,261",
            "presionDiastolica,29",
            "spo2,69", "spo2,101",
            "dolor,-1", "dolor,11",
            "gcs,2", "gcs,16"})
    void rangosEnterosFueraDeLimite(String campo, int valor) {
        NuevoPaciente p = paciente(s -> switch (campo) {
            case "frecuenciaCardiaca" -> s.frecuenciaCardiaca(valor);
            case "presionSistolica" -> s.presionSistolica(valor).presionDiastolica(Math.min(55, valor - 1));
            case "presionDiastolica" -> s.presionDiastolica(valor);
            case "spo2" -> s.spo2(valor);
            case "dolor" -> s.dolor(valor);
            case "gcs" -> s.gcs(valor);
            default -> throw new IllegalArgumentException(campo);
        });
        assertThatThrownBy(p::validar)
                .isInstanceOf(DatosInvalidosException.class)
                .satisfies(e -> org.assertj.core.api.Assertions.assertThat(((DatosInvalidosException) e).errores())
                        .extracting(ErrorCampo::campo).contains(campo));
    }

    @ParameterizedTest(name = "temperatura {0}")
    @CsvSource({"33.9", "42.1"})
    void temperaturaFueraDeRango(double temp) {
        assertThatThrownBy(() -> paciente(s -> s.temperatura(temp)).validar())
                .isInstanceOf(DatosInvalidosException.class)
                .hasMessageContaining("temperatura");
    }

    @ParameterizedTest(name = "bordes válidos: temp {0}")
    @CsvSource({"34.0", "42.0"})
    void temperaturaEnLosBordesEsValida(double temp) {
        assertThatCode(() -> paciente(s -> s.temperatura(temp)).validar()).doesNotThrowAnyException();
    }

    @Test
    void diastolicaDebeSerMenorQueSistolica() {
        assertThatThrownBy(() -> paciente(s -> s.presionSistolica(100).presionDiastolica(100)).validar())
                .isInstanceOf(DatosInvalidosException.class)
                .hasMessageContaining("presionDiastolica")
                .hasMessageContaining("menor que la presión sistólica");
    }

    @Test
    void validaNombreEdadYQueja() {
        NuevoPaciente p = new NuevoPaciente("Al", 121, paciente(s -> s).signosVitales(), " ");
        assertThatThrownBy(p::validar)
                .isInstanceOf(DatosInvalidosException.class)
                .satisfies(e -> org.assertj.core.api.Assertions.assertThat(((DatosInvalidosException) e).errores())
                        .extracting(ErrorCampo::campo)
                        .containsExactlyInAnyOrder("nombreCompleto", "edad", "quejaPrincipal"));
    }

    @Test
    void reportaTodosLosErroresALaVez() {
        NuevoPaciente p = paciente(s -> s.spo2(50).gcs(1).temperatura(45));
        assertThatThrownBy(p::validar)
                .isInstanceOf(DatosInvalidosException.class)
                .satisfies(e -> org.assertj.core.api.Assertions.assertThat(((DatosInvalidosException) e).errores())
                        .extracting(ErrorCampo::campo)
                        .containsExactlyInAnyOrder("spo2", "gcs", "temperatura"));
    }
}
