package co.com.vidacruz.triage.usecase.reporte;

import co.com.vidacruz.triage.model.exceptions.DatosInvalidosException;
import co.com.vidacruz.triage.model.exceptions.ErrorCampo;
import co.com.vidacruz.triage.model.gateways.ReporteOperacionRepository;
import co.com.vidacruz.triage.model.reporte.ReporteOperacionHora;
import lombok.RequiredArgsConstructor;
import reactor.core.publisher.Flux;

import java.time.Duration;
import java.time.Instant;
import java.util.List;

/** RF-05: reporte de operación agrupado por hora. Los agregados se calculan en la base de datos. */
@RequiredArgsConstructor
public class GenerarReporteOperacionUseCase {

    public static final Duration RANGO_MAXIMO = Duration.ofDays(31);

    private final ReporteOperacionRepository reportes;

    public Flux<ReporteOperacionHora> ejecutar(Instant desde, Instant hasta) {
        return Flux.defer(() -> {
            if (desde == null || hasta == null) {
                return Flux.error(new DatosInvalidosException(List.of(
                        new ErrorCampo(desde == null ? "desde" : "hasta", "es obligatorio"))));
            }
            if (!desde.isBefore(hasta)) {
                return Flux.error(new DatosInvalidosException(List.of(
                        new ErrorCampo("hasta", "debe ser posterior a 'desde'"))));
            }
            if (Duration.between(desde, hasta).compareTo(RANGO_MAXIMO) > 0) {
                return Flux.error(new DatosInvalidosException(List.of(
                        new ErrorCampo("hasta", "el rango máximo es de " + RANGO_MAXIMO.toDays() + " días"))));
            }
            return reportes.porHora(desde, hasta);
        });
    }
}
