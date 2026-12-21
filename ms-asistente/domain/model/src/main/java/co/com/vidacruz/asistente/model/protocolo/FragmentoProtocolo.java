package co.com.vidacruz.asistente.model.protocolo;

/**
 * Sección de un protocolo clínico del corpus oficial (unidad de recuperación del RAG).
 *
 * @param id        identificador estable, por ejemplo {@code PROTO-001#medidas-iniciales}
 * @param protocolo código del protocolo, por ejemplo {@code PROTO-001}
 * @param titulo    título del protocolo
 * @param seccion   nombre de la sección, por ejemplo {@code Medidas iniciales}
 * @param contenido texto de la sección
 */
public record FragmentoProtocolo(String id, String protocolo, String titulo, String seccion, String contenido) {
}
