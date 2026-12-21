package co.com.vidacruz.asistente.model.consulta;

import java.util.List;

/** Respuesta final del asistente, ya validada por los guardrails (RN-05). */
public record RespuestaAsistente(String respuesta, List<Fuente> fuentes, ResultadoConsulta resultado) {

    public static final String AVISO_SIN_PROTOCOLO =
            "No existe un protocolo disponible en el corpus oficial para responder esta pregunta.";

    public RespuestaAsistente {
        fuentes = fuentes == null ? List.of() : List.copyOf(fuentes);
    }

    /** Aviso exclusivo, sin ningún contenido clínico generado. */
    public static RespuestaAsistente sinProtocolo() {
        return new RespuestaAsistente(AVISO_SIN_PROTOCOLO, List.of(), ResultadoConsulta.SIN_PROTOCOLO);
    }
}
