package co.com.vidacruz.asistente.ia;

import co.com.vidacruz.asistente.model.consulta.BorradorRespuesta;
import co.com.vidacruz.asistente.model.protocolo.FragmentoProtocolo;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class CorpusYModeloTest {

    private static final String PROTOCOLO = """
            ---
            protocolo: PROTO-001
            titulo: Crisis Hipertensiva, manejo inicial
            # comentario ignorado
            ---

            ## Definición

            Presión arterial mayor o igual a 180/120 mmHg.

            ## Medidas iniciales

            Reconfirmar la presión
            tras 5 minutos de reposo.
            """;

    @Test
    void fragmentaPorSeccionConMetadatos() {
        List<FragmentoProtocolo> f = CorpusProtocolos.fragmentar(PROTOCOLO, "PROTO-001.md");

        assertThat(f).hasSize(2);
        assertThat(f.get(1).id()).isEqualTo("PROTO-001#medidas-iniciales");
        assertThat(f.get(1).protocolo()).isEqualTo("PROTO-001");
        assertThat(f.get(1).titulo()).isEqualTo("Crisis Hipertensiva, manejo inicial");
        assertThat(f.get(1).seccion()).isEqualTo("Medidas iniciales");
        assertThat(f.get(1).contenido()).isEqualTo("Reconfirmar la presión\ntras 5 minutos de reposo.");
        assertThat(f.getFirst().id()).isEqualTo("PROTO-001#definicion");
        assertThat(CorpusProtocolos.textoIndexable(f.get(1)))
                .startsWith("PROTO-001 - Crisis Hipertensiva, manejo inicial. Sección: Medidas iniciales.");
    }

    @Test
    void rechazaProtocolosSinFrontMatterOSinSecciones() {
        assertThatThrownBy(() -> CorpusProtocolos.fragmentar("## Sección\ntexto", "x.md"))
                .hasMessageContaining("front matter");
        assertThatThrownBy(() -> CorpusProtocolos.fragmentar("---\nprotocolo: P\ntitulo: T\n---\ntexto", "x.md"))
                .hasMessageContaining("secciones");
        assertThatThrownBy(() -> CorpusProtocolos.fragmentar("---\ntitulo: T\n---\n## A\nb", "x.md"))
                .hasMessageContaining("protocolo");
    }

    private final ModeloLenguajeChat modelo = new ModeloLenguajeChat(null, null, new ObjectMapper());

    @Test
    void interpretaElJsonDelModelo() {
        BorradorRespuesta b = modelo.interpretar("""
                {"respuesta": "Reconfirmar la presión.", "fuentes": ["F1", "F2"], "sinCoincidencia": false}""");
        assertThat(b.respuesta()).isEqualTo("Reconfirmar la presión.");
        assertThat(b.referencias()).containsExactly("F1", "F2");
        assertThat(b.sinCoincidencia()).isFalse();
    }

    @Test
    void toleraCercasDeMarkdown() {
        BorradorRespuesta b = modelo.interpretar("```json\n{\"respuesta\":\"x\",\"fuentes\":[\"F1\"]}\n```");
        assertThat(b.referencias()).containsExactly("F1");
    }

    @Test
    void salidaNoJsonSeTrataComoSinCoincidencia() {
        assertThat(modelo.interpretar("La metformina es el tratamiento de primera línea").sinCoincidencia()).isTrue();
        assertThat(modelo.interpretar("").sinCoincidencia()).isTrue();
        assertThat(modelo.interpretar((String) null).sinCoincidencia()).isTrue();
    }

    @Test
    void elMensajeAlModeloEtiquetaCadaFragmento() {
        String mensaje = ModeloLenguajeChat.mensajeUsuario("¿pregunta?", List.of(
                new co.com.vidacruz.asistente.model.consulta.ReferenciaContexto("F1",
                        CorpusProtocolos.fragmentar(PROTOCOLO, "p").get(1))));
        assertThat(mensaje).contains("<contexto>").contains("[F1] PROTO-001 - Crisis Hipertensiva, manejo inicial")
                .contains("Sección: Medidas iniciales").endsWith("Pregunta: ¿pregunta?");
    }
}
