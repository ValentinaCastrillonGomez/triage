package co.com.vidacruz.asistente.model.consulta;

import java.util.List;

/**
 * Respuesta tal como la propone el modelo de lenguaje, antes de pasar por los guardrails.
 *
 * @param respuesta       texto propuesto
 * @param referencias     etiquetas de contexto que el modelo declara haber usado
 * @param sinCoincidencia el modelo indica que el contexto no responde la pregunta
 */
public record BorradorRespuesta(String respuesta, List<String> referencias, boolean sinCoincidencia) {

    public BorradorRespuesta {
        referencias = referencias == null ? List.of() : List.copyOf(referencias);
    }

    public static BorradorRespuesta vacia() {
        return new BorradorRespuesta("", List.of(), true);
    }
}
