package co.com.vidacruz.asistente.ia;

import co.com.vidacruz.asistente.model.protocolo.FragmentoProtocolo;

import java.text.Normalizer;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/**
 * Convierte un protocolo en Markdown en fragmentos por sección.
 * <pre>
 * ---
 * protocolo: PROTO-001
 * titulo: Crisis Hipertensiva, manejo inicial
 * ---
 * ## Medidas iniciales
 * texto...
 * </pre>
 * Las líneas que empiezan con {@code #} dentro del front matter son comentarios.
 */
public final class CorpusProtocolos {

    private CorpusProtocolos() {
    }

    public static List<FragmentoProtocolo> fragmentar(String markdown, String origen) {
        String texto = markdown.replace("\r\n", "\n").strip();
        if (!texto.startsWith("---")) {
            throw new IllegalArgumentException("El protocolo " + origen + " no tiene front matter");
        }
        int fin = texto.indexOf("\n---", 3);
        if (fin < 0) {
            throw new IllegalArgumentException("Front matter sin cerrar en " + origen);
        }
        Map<String, String> meta = new LinkedHashMap<>();
        for (String linea : texto.substring(3, fin).split("\n")) {
            String l = linea.strip();
            int dosPuntos = l.indexOf(':');
            if (!l.isEmpty() && !l.startsWith("#") && dosPuntos > 0) {
                meta.put(l.substring(0, dosPuntos).strip(), l.substring(dosPuntos + 1).strip());
            }
        }
        String protocolo = requerido(meta, "protocolo", origen);
        String titulo = requerido(meta, "titulo", origen);

        List<FragmentoProtocolo> fragmentos = new ArrayList<>();
        String seccion = null;
        StringBuilder contenido = new StringBuilder();
        for (String linea : texto.substring(fin + 4).split("\n")) {
            if (linea.startsWith("## ")) {
                agregar(fragmentos, protocolo, titulo, seccion, contenido);
                seccion = linea.substring(3).strip();
                contenido.setLength(0);
            } else if (seccion != null) {
                contenido.append(linea).append('\n');
            }
        }
        agregar(fragmentos, protocolo, titulo, seccion, contenido);
        if (fragmentos.isEmpty()) {
            throw new IllegalArgumentException("El protocolo " + origen + " no tiene secciones '## '");
        }
        return fragmentos;
    }

    /** Texto que se embebe: incluye protocolo, título y sección para dar contexto semántico al fragmento. */
    public static String textoIndexable(FragmentoProtocolo f) {
        return "%s - %s. Sección: %s. %s".formatted(f.protocolo(), f.titulo(), f.seccion(), f.contenido());
    }

    private static void agregar(List<FragmentoProtocolo> destino, String protocolo, String titulo, String seccion,
                                StringBuilder contenido) {
        String texto = contenido.toString().strip();
        if (seccion != null && !texto.isEmpty()) {
            destino.add(new FragmentoProtocolo(protocolo + "#" + slug(seccion), protocolo, titulo, seccion, texto));
        }
    }

    private static String requerido(Map<String, String> meta, String clave, String origen) {
        String valor = meta.get(clave);
        if (valor == null || valor.isBlank()) {
            throw new IllegalArgumentException("Falta '" + clave + "' en el front matter de " + origen);
        }
        return valor;
    }

    static String slug(String texto) {
        return Normalizer.normalize(texto, Normalizer.Form.NFD).replaceAll("\\p{M}", "")
                .toLowerCase(Locale.ROOT).replaceAll("[^a-z0-9]+", "-").replaceAll("(^-|-$)", "");
    }
}
