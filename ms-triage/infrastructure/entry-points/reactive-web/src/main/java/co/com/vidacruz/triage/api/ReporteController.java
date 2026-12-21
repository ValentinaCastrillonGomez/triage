package co.com.vidacruz.triage.api;

import co.com.vidacruz.triage.model.exceptions.DatosInvalidosException;
import co.com.vidacruz.triage.model.exceptions.ErrorCampo;
import co.com.vidacruz.triage.model.reporte.ReporteOperacionHora;
import co.com.vidacruz.triage.usecase.reporte.GenerarReporteOperacionUseCase;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import reactor.core.publisher.Flux;

import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.time.format.DateTimeParseException;
import java.util.List;

@RestController
@RequestMapping("/triage/reportes")
@RequiredArgsConstructor
public class ReporteController {

    private final GenerarReporteOperacionUseCase generarReporte;

    /**
     * {@code desde}/{@code hasta} en ISO 8601. Se aceptan con zona ({@code 2026-12-20T00:00:00-05:00}),
     * sin zona (se asume UTC) o solo fecha (inicio del día UTC). El rango es {@code [desde, hasta)}.
     */
    @GetMapping("/operacion")
    public Flux<ReporteOperacionHora> operacion(@RequestParam(required = false) String desde,
                                                @RequestParam(required = false) String hasta) {
        return Flux.defer(() -> generarReporte.ejecutar(instante("desde", desde), instante("hasta", hasta)));
    }

    static Instant instante(String campo, String valor) {
        if (valor == null || valor.isBlank()) {
            return null;
        }
        String v = valor.trim();
        try {
            return OffsetDateTime.parse(v).toInstant();
        } catch (DateTimeParseException ignorada) {
            // probar los formatos sin zona
        }
        try {
            return LocalDateTime.parse(v).toInstant(ZoneOffset.UTC);
        } catch (DateTimeParseException ignorada) {
            // probar solo fecha
        }
        try {
            return LocalDate.parse(v).atStartOfDay(ZoneOffset.UTC).toInstant();
        } catch (DateTimeParseException e) {
            throw new DatosInvalidosException(List.of(new ErrorCampo(campo,
                    "formato ISO 8601 inválido '%s' (ejemplo: 2026-12-20T00:00:00Z)".formatted(valor))));
        }
    }
}
