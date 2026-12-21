package co.com.vidacruz.triage.usecase.reporte;

import co.com.vidacruz.triage.model.exceptions.DatosInvalidosException;
import co.com.vidacruz.triage.model.gateways.ReporteOperacionRepository;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import reactor.core.publisher.Flux;
import reactor.test.StepVerifier;

import java.time.Duration;
import java.time.Instant;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class GenerarReporteOperacionUseCaseTest {

    private static final Instant DESDE = Instant.parse("2026-12-20T00:00:00Z");

    @Mock ReporteOperacionRepository reportes;

    @Test
    void delegaEnElRepositorioCuandoElRangoEsValido() {
        Instant hasta = DESDE.plus(Duration.ofDays(1));
        when(reportes.porHora(DESDE, hasta)).thenReturn(Flux.empty());
        StepVerifier.create(new GenerarReporteOperacionUseCase(reportes).ejecutar(DESDE, hasta)).verifyComplete();
        verify(reportes).porHora(DESDE, hasta);
    }

    @Test
    void rechazaRangoInvertidoOVacio() {
        StepVerifier.create(new GenerarReporteOperacionUseCase(reportes).ejecutar(DESDE, DESDE))
                .expectErrorSatisfies(e -> assertThat(e).isInstanceOf(DatosInvalidosException.class)
                        .hasMessageContaining("posterior"))
                .verify();
        verify(reportes, never()).porHora(any(), any());
    }

    @Test
    void rechazaRangoMayorA31Dias() {
        StepVerifier.create(new GenerarReporteOperacionUseCase(reportes)
                        .ejecutar(DESDE, DESDE.plus(Duration.ofDays(32))))
                .expectErrorSatisfies(e -> assertThat(e).hasMessageContaining("31 días"))
                .verify();
    }

    @Test
    void rechazaFechasFaltantes() {
        StepVerifier.create(new GenerarReporteOperacionUseCase(reportes).ejecutar(null, DESDE))
                .expectErrorSatisfies(e -> assertThat(e).hasMessageContaining("desde"))
                .verify();
    }
}
