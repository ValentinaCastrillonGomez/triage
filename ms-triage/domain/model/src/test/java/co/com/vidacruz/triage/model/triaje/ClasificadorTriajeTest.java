package co.com.vidacruz.triage.model.triaje;

import co.com.vidacruz.triage.model.paciente.NivelTriaje;
import co.com.vidacruz.triage.model.paciente.SignosVitales;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;

import java.util.List;

import static co.com.vidacruz.triage.model.paciente.NivelTriaje.CRITICO;
import static co.com.vidacruz.triage.model.paciente.NivelTriaje.NO_URGENTE;
import static co.com.vidacruz.triage.model.paciente.NivelTriaje.NO_URGENTE_2;
import static co.com.vidacruz.triage.model.paciente.NivelTriaje.URGENTE;
import static co.com.vidacruz.triage.model.paciente.NivelTriaje.URGENTE_2;
import static org.assertj.core.api.Assertions.assertThat;

class ClasificadorTriajeTest {

    private final ClasificadorTriaje clasificador = new ClasificadorTriaje(List.of(
            "documentos", "recolección de resultados", "renovación de recetario", "vacunación", "seguimiento"));

    /** Paciente sano de referencia: no activa ninguna condición. */
    private static SignosVitales.SignosVitalesBuilder normal() {
        return SignosVitales.builder()
                .frecuenciaCardiaca(72).presionSistolica(120).presionDiastolica(80)
                .spo2(98).temperatura(36.5).dolor(0).gcs(15);
    }

    @DisplayName("Pacientes de ejemplo E1-E6")
    @ParameterizedTest(name = "{0}: {9} -> {10}")
    @CsvSource(delimiter = '|', textBlock = """
            E1 | 130 | 180 | 110 | 97 | 36.8 | 8 | 15 | Dolor torácico           | CRITICO
            E2 |  95 | 150 |  95 | 91 | 37.0 | 4 | 15 | Dificultad para respirar | URGENTE
            E3 |  88 | 130 |  85 | 98 | 38.2 | 6 | 15 | Fiebre                   | URGENTE_2
            E4 |  72 | 120 |  80 | 99 | 36.5 | 2 | 15 | Herida por cortar        | NO_URGENTE
            E5 |  70 | 115 |  75 | 99 | 36.4 | 0 | 15 | Renovación de recetario  | NO_URGENTE_2
            E6 |  35 |  80 |  50 | 85 | 35.9 | 0 |  6 | Inconsciente             | CRITICO
            """)
    void clasificaCasosDeReferencia(String caso, int fc, int sis, int dia, int spo2, double temp, int dolor, int gcs,
                                    String queja, NivelTriaje esperado) {
        SignosVitales s = new SignosVitales(fc, sis, dia, spo2, temp, dolor, gcs);
        assertThat(clasificador.clasificar(s, queja)).as(caso).isEqualTo(esperado);
    }

    @Nested
    @DisplayName("Bordes de cada umbral")
    class Bordes {

        @ParameterizedTest(name = "FC {0} -> {1}")
        @CsvSource({"39,CRITICO", "40,NO_URGENTE", "89,NO_URGENTE", "90,URGENTE_2", "120,URGENTE_2", "121,CRITICO"})
        void frecuenciaCardiaca(int fc, NivelTriaje esperado) {
            assertThat(clasificador.clasificar(normal().frecuenciaCardiaca(fc).build(), "x")).isEqualTo(esperado);
        }

        @ParameterizedTest(name = "SpO2 {0} -> {1}")
        @CsvSource({"89,CRITICO", "90,URGENTE", "93,URGENTE", "94,NO_URGENTE"})
        void spo2(int spo2, NivelTriaje esperado) {
            assertThat(clasificador.clasificar(normal().spo2(spo2).build(), "x")).isEqualTo(esperado);
        }

        @ParameterizedTest(name = "Sistólica {0} -> {1}")
        @CsvSource({"89,CRITICO", "90,URGENTE", "100,URGENTE", "101,NO_URGENTE"})
        void presionSistolica(int sis, NivelTriaje esperado) {
            assertThat(clasificador.clasificar(normal().presionSistolica(sis).presionDiastolica(60).build(), "x"))
                    .isEqualTo(esperado);
        }

        @ParameterizedTest(name = "GCS {0} -> {1}")
        @CsvSource({"8,CRITICO", "9,URGENTE", "13,URGENTE", "14,NO_URGENTE"})
        void gcs(int gcs, NivelTriaje esperado) {
            assertThat(clasificador.clasificar(normal().gcs(gcs).build(), "x")).isEqualTo(esperado);
        }

        @ParameterizedTest(name = "Temperatura {0} -> {1}")
        @CsvSource({"37.9,NO_URGENTE", "38.0,URGENTE_2", "38.4,URGENTE_2", "38.5,URGENTE"})
        void temperatura(double temp, NivelTriaje esperado) {
            assertThat(clasificador.clasificar(normal().temperatura(temp).build(), "x")).isEqualTo(esperado);
        }

        @ParameterizedTest(name = "Dolor {0} -> {1}")
        @CsvSource({"6,NO_URGENTE", "7,URGENTE_2", "10,URGENTE_2"})
        void dolor(int dolor, NivelTriaje esperado) {
            assertThat(clasificador.clasificar(normal().dolor(dolor).build(), "x")).isEqualTo(esperado);
        }
    }

    @Nested
    @DisplayName("Prioridad entre niveles")
    class Prioridad {

        @Test
        void rigeElNivelMasGraveCuandoSeCumplenVarios() {
            // Nivel 3 (FC 95, dolor 8) + nivel 2 (temp 39) + nivel 1 (SpO2 85)
            SignosVitales s = normal().frecuenciaCardiaca(95).dolor(8).temperatura(39.0).spo2(85).build();
            assertThat(clasificador.clasificar(s, "x")).isEqualTo(CRITICO);
        }

        @Test
        void quejaAdministrativaNoBajaElNivelDeUnPacienteConSignosAlterados() {
            SignosVitales s = normal().temperatura(38.2).build();
            assertThat(clasificador.clasificar(s, "Renovación de recetario")).isEqualTo(URGENTE_2);
        }

        @Test
        void nivelCuatroSinQuejaAdministrativa() {
            assertThat(clasificador.clasificar(normal().build(), "Esguince de tobillo")).isEqualTo(NO_URGENTE);
        }

        @Test
        void nivelDosGanaANivelTres() {
            assertThat(clasificador.clasificar(normal().frecuenciaCardiaca(110).spo2(92).build(), "x"))
                    .isEqualTo(URGENTE);
        }
    }

    @Nested
    @DisplayName("Quejas administrativas (nivel 5)")
    class QuejasAdministrativas {

        @ParameterizedTest(name = "\"{0}\"")
        @ValueSource(strings = {"Renovación de recetario", "RENOVACION DE RECETARIO", "  renovación   de recetario ",
                "Documentos", "Recolección de resultados", "Vacunación", "seguimiento"})
        void reconoceVariantesNormalizadas(String queja) {
            assertThat(clasificador.clasificar(normal().build(), queja)).isEqualTo(NO_URGENTE_2);
        }

        @ParameterizedTest(name = "\"{0}\"")
        @ValueSource(strings = {"Dolor abdominal", "Herida por cortar", "Fiebre",
                "Seguimiento de herida infectada", "Documentos perdidos tras caída", "Reacción a la vacunación"})
        void quejasClinicasSonNivelCuatro(String queja) {
            assertThat(clasificador.clasificar(normal().build(), queja)).isEqualTo(NO_URGENTE);
        }

        @Test
        void quejaNulaOVaciaNoEsAdministrativa() {
            assertThat(clasificador.esQuejaAdministrativa(null)).isFalse();
            assertThat(clasificador.esQuejaAdministrativa("  ")).isFalse();
        }
    }
}
