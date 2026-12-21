package co.com.vidacruz.triage.model.paciente;

/**
 * Niveles de triaje (RN-01) ordenados de mayor a menor gravedad.
 * El SLA por defecto corresponde a RN-02; el valor efectivo lo define {@code PoliticaSla}.
 */
public enum NivelTriaje {
    CRITICO(1, 5),
    URGENTE(2, 10),
    URGENTE_2(3, 30),
    NO_URGENTE(4, 60),
    NO_URGENTE_2(5, 120);

    private final int prioridad;
    private final int slaMinutosPorDefecto;

    NivelTriaje(int prioridad, int slaMinutosPorDefecto) {
        this.prioridad = prioridad;
        this.slaMinutosPorDefecto = slaMinutosPorDefecto;
    }

    public int prioridad() {
        return prioridad;
    }

    public int slaMinutosPorDefecto() {
        return slaMinutosPorDefecto;
    }
}
