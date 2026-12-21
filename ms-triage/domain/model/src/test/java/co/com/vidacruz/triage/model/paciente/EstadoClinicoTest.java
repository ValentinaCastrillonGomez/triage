package co.com.vidacruz.triage.model.paciente;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

import static org.assertj.core.api.Assertions.assertThat;

class EstadoClinicoTest {

    @ParameterizedTest(name = "{0} -> {1} = {2}")
    @CsvSource({
            "REGISTRADO,EN_CONSULTA,true",
            "REGISTRADO,ALTA,true",
            "EN_CONSULTA,ALTA,true",
            "REGISTRADO,REGISTRADO,false",
            "EN_CONSULTA,REGISTRADO,false",
            "EN_CONSULTA,EN_CONSULTA,false",
            "ALTA,EN_CONSULTA,false",
            "ALTA,REGISTRADO,false",
            "ALTA,ALTA,false"})
    void matrizDeTransiciones(EstadoClinico desde, EstadoClinico hacia, boolean permitida) {
        assertThat(desde.puedeTransicionarA(hacia)).isEqualTo(permitida);
    }

    @Test
    void transicionANuloNoEsValida() {
        assertThat(EstadoClinico.REGISTRADO.puedeTransicionarA(null)).isFalse();
    }
}
