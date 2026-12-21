package co.com.vidacruz.asistente.api;

import co.com.vidacruz.asistente.model.consulta.Fuente;
import co.com.vidacruz.asistente.model.urgencias.EstadoUrgencias;
import co.com.vidacruz.asistente.usecase.consulta.ConsultarProtocolosUseCase;
import co.com.vidacruz.asistente.usecase.urgencias.ConsultarEstadoUrgenciasUseCase;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;
import reactor.core.publisher.Mono;

import java.util.List;

@RestController
@RequestMapping("/asistente")
@RequiredArgsConstructor
public class AsistenteController {

    private final ConsultarProtocolosUseCase consultarProtocolos;
    private final ConsultarEstadoUrgenciasUseCase consultarEstado;

    public record ConsultaRequest(@NotBlank(message = "es obligatoria") String pregunta) {
    }

    public record ConsultaResponse(String respuesta, List<Fuente> fuentes) {
    }

    @PostMapping("/consulta")
    public Mono<ConsultaResponse> consultar(@Valid @RequestBody ConsultaRequest request) {
        return consultarProtocolos.ejecutar(request.pregunta())
                .map(r -> new ConsultaResponse(r.respuesta(), r.fuentes()));
    }

    @GetMapping("/estado-urgencias")
    public Mono<EstadoUrgencias> estadoUrgencias() {
        return consultarEstado.ejecutar();
    }
}
