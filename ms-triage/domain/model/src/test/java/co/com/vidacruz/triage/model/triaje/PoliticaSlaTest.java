package co.com.vidacruz.triage.model.triaje;

import co.com.vidacruz.triage.model.paciente.NivelTriaje;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class PoliticaSlaTest {

    @ParameterizedTest(name = "{0} -> {1} min")
    @CsvSource({"CRITICO,5", "URGENTE,10", "URGENTE_2,30", "NO_URGENTE,60", "NO_URGENTE_2,120"})
    void valoresPorDefectoDeRn02(NivelTriaje nivel, int minutos) {
        assertThat(PoliticaSla.porDefecto().slaMinutos(nivel)).isEqualTo(minutos);
    }

    @Test
    void permiteSobrescribirNivelesYConservaLosDemas() {
        PoliticaSla politica = new PoliticaSla(Map.of(NivelTriaje.CRITICO, 1));
        assertThat(politica.slaMinutos(NivelTriaje.CRITICO)).isEqualTo(1);
        assertThat(politica.slaMinutos(NivelTriaje.URGENTE)).isEqualTo(10);
    }

    @Test
    void rechazaSlaNoPositivo() {
        assertThatThrownBy(() -> new PoliticaSla(Map.of(NivelTriaje.URGENTE, 0)))
                .isInstanceOf(IllegalArgumentException.class);
    }
}
