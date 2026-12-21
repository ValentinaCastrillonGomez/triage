package co.com.vidacruz.triage.model.gateways;

import co.com.vidacruz.triage.model.reporte.ReporteOperacionHora;
import reactor.core.publisher.Flux;

import java.time.Instant;

public interface ReporteOperacionRepository {

    /** Agregados por hora de los pacientes registrados en {@code [desde, hasta)}, ordenados por hora. */
    Flux<ReporteOperacionHora> porHora(Instant desde, Instant hasta);
}
