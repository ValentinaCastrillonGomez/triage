package co.com.vidacruz.triage.model.evento;

/** Eventos publicados en el topic de triaje. El código es el valor que viaja en {@code eventType}. */
public enum TipoEventoTriaje {
    PACIENTE_REGISTRADO("paciente_registrado"),
    PACIENTE_EN_CONSULTA("paciente_en_consulta"),
    PACIENTE_ALTA("paciente_alta"),
    PACIENTE_ESCALADO("paciente_escalado");

    private final String codigo;

    TipoEventoTriaje(String codigo) {
        this.codigo = codigo;
    }

    public String codigo() {
        return codigo;
    }
}
