package co.com.vidacruz.asistente.model.consulta;

import co.com.vidacruz.asistente.model.protocolo.FragmentoProtocolo;

/**
 * Fragmento entregado al modelo como contexto, identificado con una etiqueta corta ({@code F1}, {@code F2}...).
 * El modelo cita etiquetas, nunca códigos de protocolo: así no puede inventar una fuente que no se le entregó.
 */
public record ReferenciaContexto(String etiqueta, FragmentoProtocolo fragmento) {
}
