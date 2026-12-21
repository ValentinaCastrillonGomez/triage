package co.com.vidacruz.asistente.model.protocolo;

/** Fragmento devuelto por la búsqueda semántica junto con su similitud con la pregunta (0..1). */
public record FragmentoRecuperado(FragmentoProtocolo fragmento, double similitud) {
}
