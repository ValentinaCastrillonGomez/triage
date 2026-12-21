package co.com.vidacruz.asistente.model.consulta;

import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.function.Function;
import java.util.stream.Collectors;

/**
 * Regla RN-05 (anti-alucinación), aplicada después del modelo:
 * <ul>
 *   <li>Si el modelo declara que no hay coincidencia, o la respuesta está vacía -> aviso fijo.</li>
 *   <li>Toda referencia citada debe corresponder a un fragmento <b>efectivamente recuperado</b> para esta
 *       pregunta. Si alguna no existe, la respuesta completa se considera inválida -> aviso fijo.</li>
 *   <li>Sin ninguna fuente válida -> aviso fijo.</li>
 *   <li>Las fuentes se construyen con los metadatos de los fragmentos, nunca con texto del modelo.</li>
 * </ul>
 */
public final class GuardrailCitas {

    private GuardrailCitas() {
    }

    public static RespuestaAsistente validar(BorradorRespuesta borrador, List<ReferenciaContexto> contexto) {
        if (borrador == null || borrador.sinCoincidencia()
                || borrador.respuesta() == null || borrador.respuesta().isBlank()
                || borrador.referencias().isEmpty()) {
            return RespuestaAsistente.sinProtocolo();
        }
        Map<String, ReferenciaContexto> porEtiqueta = contexto.stream()
                .collect(Collectors.toMap(r -> normalizar(r.etiqueta()), Function.identity(), (a, b) -> a));

        Set<Fuente> fuentes = new LinkedHashSet<>();
        for (String referencia : borrador.referencias()) {
            ReferenciaContexto ref = porEtiqueta.get(normalizar(referencia));
            if (ref == null) {
                return RespuestaAsistente.sinProtocolo();
            }
            fuentes.add(new Fuente(ref.fragmento().protocolo(), ref.fragmento().seccion()));
        }
        return new RespuestaAsistente(borrador.respuesta().trim(), List.copyOf(fuentes), ResultadoConsulta.RESPONDIDA);
    }

    /** Tolera variaciones de formato como {@code [F1]}, {@code f1} o {@code " F1 "}. */
    static String normalizar(String etiqueta) {
        return etiqueta == null ? "" : etiqueta.replaceAll("[\\[\\]\\s]", "").toUpperCase(Locale.ROOT);
    }
}
