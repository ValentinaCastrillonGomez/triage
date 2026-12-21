package co.com.vidacruz.asistente.metrics;

import co.com.vidacruz.asistente.model.consulta.ResultadoConsulta;
import co.com.vidacruz.asistente.model.gateways.MetricasAsistente;
import co.com.vidacruz.asistente.model.urgencias.NivelTriaje;
import io.micrometer.core.instrument.Counter;
import io.micrometer.core.instrument.MeterRegistry;
import org.springframework.stereotype.Component;

import java.util.EnumMap;
import java.util.Map;

/**
 * {@code asistente_consultas_total{resultado}} y {@code asistente_alertas_total{nivel}}.
 * La latencia del LLM se mide en el adaptador de IA ({@code asistente_llm_latencia_seconds}).
 */
@Component
public class MicrometerMetricasAsistente implements MetricasAsistente {

    private final Map<ResultadoConsulta, Counter> consultas = new EnumMap<>(ResultadoConsulta.class);
    private final Map<NivelTriaje, Counter> alertas = new EnumMap<>(NivelTriaje.class);

    public MicrometerMetricasAsistente(MeterRegistry registry) {
        for (ResultadoConsulta r : ResultadoConsulta.values()) {
            consultas.put(r, Counter.builder("asistente.consultas").description("Consultas al asistente por resultado")
                    .tag("resultado", r.name()).register(registry));
        }
        for (NivelTriaje n : NivelTriaje.values()) {
            alertas.put(n, Counter.builder("asistente.alertas").description("Alertas de escalamiento emitidas")
                    .tag("nivel", n.name()).register(registry));
        }
    }

    @Override
    public void consultaResuelta(ResultadoConsulta resultado) {
        consultas.get(resultado).increment();
    }

    @Override
    public void alertaEmitida(NivelTriaje nivel) {
        alertas.get(nivel).increment();
    }
}
