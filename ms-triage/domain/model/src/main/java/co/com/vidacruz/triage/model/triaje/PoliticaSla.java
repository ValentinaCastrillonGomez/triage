package co.com.vidacruz.triage.model.triaje;

import co.com.vidacruz.triage.model.paciente.NivelTriaje;

import java.util.EnumMap;
import java.util.Map;

/**
 * Regla RN-02: SLA (minutos desde el registro hasta entrar a consulta) por nivel.
 * <p>
 * Los valores son configurables; si falta un nivel se usa el valor por defecto de RN-02.
 * El {@code factor} escala el tiempo real de vencimiento sin cambiar el SLA informado
 * (por ejemplo, 0.1 hace que un SLA de 5 minutos venza a los 30 segundos), para poder
 * demostrar el escalamiento sin esperar decenas de minutos.
 */
public final class PoliticaSla {

    private final Map<NivelTriaje, Integer> minutos;
    private final double factor;

    public PoliticaSla(Map<NivelTriaje, Integer> configurados, double factor) {
        if (!(factor > 0)) {
            throw new IllegalArgumentException("El factor de SLA debe ser positivo");
        }
        EnumMap<NivelTriaje, Integer> valores = new EnumMap<>(NivelTriaje.class);
        for (NivelTriaje nivel : NivelTriaje.values()) {
            Integer valor = configurados == null ? null : configurados.get(nivel);
            if (valor != null && valor <= 0) {
                throw new IllegalArgumentException("El SLA de " + nivel + " debe ser positivo");
            }
            valores.put(nivel, valor == null ? nivel.slaMinutosPorDefecto() : valor);
        }
        this.minutos = Map.copyOf(valores);
        this.factor = factor;
    }

    public PoliticaSla(Map<NivelTriaje, Integer> configurados) {
        this(configurados, 1.0);
    }

    public static PoliticaSla porDefecto() {
        return new PoliticaSla(Map.of());
    }

    public int slaMinutos(NivelTriaje nivel) {
        return minutos.get(nivel);
    }

    public double factor() {
        return factor;
    }
}
