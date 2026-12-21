package co.com.vidacruz.triage.metrics;

import co.com.vidacruz.triage.model.gateways.MetricasTriaje;
import co.com.vidacruz.triage.model.paciente.EstadoClinico;
import co.com.vidacruz.triage.model.paciente.NivelTriaje;
import io.micrometer.core.instrument.Counter;
import io.micrometer.core.instrument.MeterRegistry;
import org.springframework.stereotype.Component;

import java.util.Arrays;
import java.util.EnumMap;
import java.util.Map;
import java.util.function.Function;

/**
 * Métricas de negocio expuestas en {@code /actuator/prometheus}:
 * <ul>
 *   <li>{@code triage_clasificaciones_total{nivel}}</li>
 *   <li>{@code triage_escalamientos_total{nivel}}</li>
 *   <li>{@code triage_transiciones_total{estado}}</li>
 * </ul>
 * Los contadores se registran al arrancar (en 0) para que las series existan desde el inicio.
 */
@Component
public class MicrometerMetricasTriaje implements MetricasTriaje {

    private final Map<NivelTriaje, Counter> clasificaciones;
    private final Map<NivelTriaje, Counter> escalamientos;
    private final Map<EstadoClinico, Counter> transiciones;

    public MicrometerMetricasTriaje(MeterRegistry registry) {
        this.clasificaciones = contadores(NivelTriaje.class, nivel -> Counter.builder("triage.clasificaciones")
                .description("Pacientes clasificados por nivel de triaje")
                .tag("nivel", nivel.name()).register(registry));
        this.escalamientos = contadores(NivelTriaje.class, nivel -> Counter.builder("triage.escalamientos")
                .description("Pacientes escalados por superar su SLA")
                .tag("nivel", nivel.name()).register(registry));
        this.transiciones = contadores(EstadoClinico.class, estado -> Counter.builder("triage.transiciones")
                .description("Cambios de estado clínico por estado destino")
                .tag("estado", estado.name()).register(registry));
    }

    private static <E extends Enum<E>> Map<E, Counter> contadores(Class<E> tipo, Function<E, Counter> crear) {
        Map<E, Counter> mapa = new EnumMap<>(tipo);
        Arrays.stream(tipo.getEnumConstants()).forEach(valor -> mapa.put(valor, crear.apply(valor)));
        return mapa;
    }

    @Override
    public void pacienteClasificado(NivelTriaje nivel) {
        clasificaciones.get(nivel).increment();
    }

    @Override
    public void pacienteEscalado(NivelTriaje nivel) {
        escalamientos.get(nivel).increment();
    }

    @Override
    public void cambioDeEstado(EstadoClinico destino) {
        transiciones.get(destino).increment();
    }
}
