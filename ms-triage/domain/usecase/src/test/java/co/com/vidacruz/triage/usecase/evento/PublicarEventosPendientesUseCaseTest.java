package co.com.vidacruz.triage.usecase.evento;

import co.com.vidacruz.triage.model.evento.EventoPendiente;
import co.com.vidacruz.triage.model.gateways.BandejaEventosPendientes;
import co.com.vidacruz.triage.model.gateways.PublicadorEventos;
import co.com.vidacruz.triage.model.gateways.UnidadDeTrabajo;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;
import reactor.test.StepVerifier;

import java.util.UUID;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.inOrder;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class PublicarEventosPendientesUseCaseTest {

    @Mock BandejaEventosPendientes bandeja;
    @Mock PublicadorEventos publicador;
    @Mock UnidadDeTrabajo unidadDeTrabajo;

    private PublicarEventosPendientesUseCase useCase;

    private final EventoPendiente e1 = evento();
    private final EventoPendiente e2 = evento();
    private final EventoPendiente e3 = evento();

    private static EventoPendiente evento() {
        return new EventoPendiente(UUID.randomUUID(), UUID.randomUUID(), "paciente_registrado", "{}", null);
    }

    @BeforeEach
    void setUp() {
        useCase = new PublicarEventosPendientesUseCase(bandeja, publicador, unidadDeTrabajo);
        when(unidadDeTrabajo.enTransaccion(any())).thenAnswer(inv -> inv.getArgument(0));
    }

    @Test
    void publicaYMarcaTodosLosPendientesEnOrden() {
        when(bandeja.tomarPendientes(10)).thenReturn(Flux.just(e1, e2, e3));
        when(publicador.publicar(any())).thenReturn(Mono.empty());
        when(bandeja.marcarPublicado(any())).thenReturn(Mono.empty());

        StepVerifier.create(useCase.ejecutar(10)).expectNext(3L).verifyComplete();

        var orden = inOrder(publicador, bandeja);
        orden.verify(publicador).publicar(e1);
        orden.verify(bandeja).marcarPublicado(e1.id());
        orden.verify(publicador).publicar(e2);
        orden.verify(bandeja).marcarPublicado(e2.id());
        orden.verify(publicador).publicar(e3);
        orden.verify(bandeja).marcarPublicado(e3.id());
    }

    @Test
    void anteUnFalloSeDetieneParaPreservarElOrdenYNoMarcaElFallido() {
        when(bandeja.tomarPendientes(10)).thenReturn(Flux.just(e1, e2, e3));
        when(publicador.publicar(e1)).thenReturn(Mono.empty());
        when(publicador.publicar(e2)).thenReturn(Mono.error(new RuntimeException("broker caído")));
        when(bandeja.marcarPublicado(any())).thenReturn(Mono.empty());
        when(bandeja.registrarFallo(any())).thenReturn(Mono.empty());

        StepVerifier.create(useCase.ejecutar(10)).expectNext(1L).verifyComplete();

        verify(bandeja).marcarPublicado(e1.id());
        verify(bandeja, never()).marcarPublicado(e2.id());
        verify(bandeja).registrarFallo(e2.id());
        verify(publicador, never()).publicar(e3);
    }

    @Test
    void sinPendientesNoPublicaNada() {
        when(bandeja.tomarPendientes(10)).thenReturn(Flux.empty());
        StepVerifier.create(useCase.ejecutar(10)).expectNext(0L).verifyComplete();
        verify(publicador, never()).publicar(any());
    }
}
