package co.com.vidacruz.triage.model.triaje;

import co.com.vidacruz.triage.model.paciente.NivelTriaje;

import java.util.EnumMap;
import java.util.Map;

/**
 * Regla RN-02: SLA (minutos desde el registro hasta entrar a consulta) por nivel.
 * Los valores son configurables; si falta un nivel se usa el valor por defecto de RN-02.
 */
public final class PoliticaSla {

    private final Map<NivelTriaje, Integer> minutos;

    public PoliticaSla(Map<NivelTriaje, Integer> configurados) {
        EnumMap<NivelTriaje, Integer> valores = new EnumMap<>(NivelTriaje.class);
        for (NivelTriaje nivel : NivelTriaje.values()) {
            Integer valor = configurados == null ? null : configurados.get(nivel);
            if (valor != null && valor <= 0) {
                throw new IllegalArgumentException("El SLA de " + nivel + " debe ser positivo");
            }
            valores.put(nivel, valor == null ? nivel.slaMinutosPorDefecto() : valor);
        }
        this.minutos = Map.copyOf(valores);
    }

    public static PoliticaSla porDefecto() {
        return new PoliticaSla(Map.of());
    }

    public int slaMinutos(NivelTriaje nivel) {
        return minutos.get(nivel);
    }
}
