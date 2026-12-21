package co.com.vidacruz.asistente.model.consulta;

public enum ResultadoConsulta {
    /** Respuesta con al menos una fuente válida del corpus. */
    RESPONDIDA,
    /** No hay protocolo relevante: se devuelve únicamente el aviso fijo. */
    SIN_PROTOCOLO,
    /** El proveedor de IA no está disponible (modo degradado). */
    DEGRADADA
}
