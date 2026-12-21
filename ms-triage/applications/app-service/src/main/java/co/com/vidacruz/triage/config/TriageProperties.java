package co.com.vidacruz.triage.config;

import co.com.vidacruz.triage.model.paciente.NivelTriaje;
import org.springframework.boot.context.properties.ConfigurationProperties;

import java.util.List;
import java.util.Map;

/**
 * Parámetros de negocio configurables.
 *
 * @param sla                   SLA en minutos por nivel (RN-02)
 * @param quejasAdministrativas frases que convierten un nivel 4 en nivel 5 (RN-01)
 */
@ConfigurationProperties("triage")
public record TriageProperties(Sla sla, List<String> quejasAdministrativas) {

    public TriageProperties {
        sla = sla == null ? new Sla(Map.of()) : sla;
        quejasAdministrativas = quejasAdministrativas == null ? List.of() : List.copyOf(quejasAdministrativas);
    }

    public record Sla(Map<NivelTriaje, Integer> minutos) {
        public Sla {
            minutos = minutos == null ? Map.of() : Map.copyOf(minutos);
        }
    }
}
