package co.com.vidacruz.asistente.model.consulta;

import co.com.vidacruz.asistente.model.protocolo.FragmentoProtocolo;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

class GuardrailCitasTest {

    private static final FragmentoProtocolo MEDIDAS = new FragmentoProtocolo("PROTO-001#medidas-iniciales",
            "PROTO-001", "Crisis Hipertensiva", "Medidas iniciales", "Reconfirmar la presión...");
    private static final FragmentoProtocolo CONTRA = new FragmentoProtocolo("PROTO-001#contraindicaciones",
            "PROTO-001", "Crisis Hipertensiva", "Contraindicaciones", "Nifedipino sublingual...");
    private static final List<ReferenciaContexto> CONTEXTO = List.of(
            new ReferenciaContexto("F1", MEDIDAS), new ReferenciaContexto("F2", CONTRA));

    @Test
    void respuestaConCitasValidasConstruyeLasFuentesDesdeLosMetadatos() {
        RespuestaAsistente r = GuardrailCitas.validar(
                new BorradorRespuesta("  Reconfirmar la presión tras 5 minutos.  ", List.of("F1", "[f2]", "F1"), false),
                CONTEXTO);

        assertThat(r.resultado()).isEqualTo(ResultadoConsulta.RESPONDIDA);
        assertThat(r.respuesta()).isEqualTo("Reconfirmar la presión tras 5 minutos.");
        assertThat(r.fuentes()).containsExactly(
                new Fuente("PROTO-001", "Medidas iniciales"), new Fuente("PROTO-001", "Contraindicaciones"));
    }

    @Test
    void unaCitaInexistenteInvalidaTodaLaRespuesta() {
        RespuestaAsistente r = GuardrailCitas.validar(
                new BorradorRespuesta("Texto con fuente inventada", List.of("F1", "F7"), false), CONTEXTO);
        assertThat(r).isEqualTo(RespuestaAsistente.sinProtocolo());
    }

    @Test
    void citarUnCodigoDeProtocoloEnLugarDeUnaEtiquetaNoEsValido() {
        RespuestaAsistente r = GuardrailCitas.validar(
                new BorradorRespuesta("Texto", List.of("PROTO-999"), false), CONTEXTO);
        assertThat(r.resultado()).isEqualTo(ResultadoConsulta.SIN_PROTOCOLO);
    }

    @Test
    void sinCitasNoHayRespuesta() {
        RespuestaAsistente r = GuardrailCitas.validar(new BorradorRespuesta("Contenido clínico", List.of(), false),
                CONTEXTO);
        assertThat(r.resultado()).isEqualTo(ResultadoConsulta.SIN_PROTOCOLO);
        assertThat(r.fuentes()).isEmpty();
    }

    @Test
    void elModeloDeclaraSinCoincidenciaAunqueIncluyaTexto() {
        RespuestaAsistente r = GuardrailCitas.validar(
                new BorradorRespuesta("La metformina es de primera línea", List.of("F1"), true), CONTEXTO);
        assertThat(r.respuesta()).isEqualTo(RespuestaAsistente.AVISO_SIN_PROTOCOLO);
        assertThat(r.fuentes()).isEmpty();
    }

    @Test
    void respuestaVaciaONulaEsAvisoFijo() {
        assertThat(GuardrailCitas.validar(new BorradorRespuesta(" ", List.of("F1"), false), CONTEXTO).resultado())
                .isEqualTo(ResultadoConsulta.SIN_PROTOCOLO);
        assertThat(GuardrailCitas.validar(null, CONTEXTO).resultado()).isEqualTo(ResultadoConsulta.SIN_PROTOCOLO);
    }
}
