package co.com.vidacruz.triage.api;

import co.com.vidacruz.triage.api.dto.AuditoriaResponse;
import co.com.vidacruz.triage.api.dto.CambiarEstadoRequest;
import co.com.vidacruz.triage.api.dto.PacienteRegistradoResponse;
import co.com.vidacruz.triage.api.dto.PacienteResponse;
import co.com.vidacruz.triage.api.dto.RegistrarPacienteRequest;
import co.com.vidacruz.triage.model.exceptions.DatosInvalidosException;
import co.com.vidacruz.triage.model.exceptions.ErrorCampo;
import co.com.vidacruz.triage.model.paciente.EstadoClinico;
import co.com.vidacruz.triage.model.paciente.NuevoPaciente;
import co.com.vidacruz.triage.model.paciente.SignosVitales;
import co.com.vidacruz.triage.usecase.paciente.CambiarEstadoUseCase;
import co.com.vidacruz.triage.usecase.paciente.ConsultarPacienteUseCase;
import co.com.vidacruz.triage.usecase.paciente.RegistrarPacienteUseCase;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PatchMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.util.UriComponentsBuilder;
import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;

import java.time.Clock;
import java.util.Arrays;
import java.util.List;
import java.util.Locale;
import java.util.UUID;

@RestController
@RequestMapping("/triage/pacientes")
@RequiredArgsConstructor
public class PacienteController {

    private final RegistrarPacienteUseCase registrarPaciente;
    private final CambiarEstadoUseCase cambiarEstado;
    private final ConsultarPacienteUseCase consultarPaciente;
    private final Clock reloj;

    @PostMapping
    public Mono<ResponseEntity<PacienteRegistradoResponse>> registrar(
            @Valid @RequestBody RegistrarPacienteRequest request, UriComponentsBuilder uri) {
        return registrarPaciente.ejecutar(aNuevoPaciente(request))
                .map(p -> ResponseEntity
                        .created(uri.path("/triage/pacientes/{id}").buildAndExpand(p.id()).toUri())
                        .body(PacienteRegistradoResponse.de(p)));
    }

    @PatchMapping("/{id}/estado")
    public Mono<PacienteResponse> cambiarEstado(@PathVariable UUID id,
                                                @Valid @RequestBody CambiarEstadoRequest request) {
        return Mono.fromSupplier(() -> aEstado(request.estado()))
                .flatMap(destino -> cambiarEstado.ejecutar(id, destino))
                .map(p -> PacienteResponse.de(p, reloj.instant()));
    }

    @GetMapping("/{id}")
    public Mono<PacienteResponse> consultar(@PathVariable UUID id) {
        return consultarPaciente.porId(id).map(p -> PacienteResponse.de(p, reloj.instant()));
    }

    @GetMapping("/{id}/auditoria")
    public Flux<AuditoriaResponse> auditoria(@PathVariable UUID id) {
        return consultarPaciente.auditoria(id).map(AuditoriaResponse::de);
    }

    private static NuevoPaciente aNuevoPaciente(RegistrarPacienteRequest r) {
        return NuevoPaciente.builder()
                .nombreCompleto(r.nombreCompleto())
                .edad(r.edad())
                .quejaPrincipal(r.quejaPrincipal())
                .signosVitales(SignosVitales.builder()
                        .frecuenciaCardiaca(r.frecuenciaCardiaca())
                        .presionSistolica(r.presionSistolica())
                        .presionDiastolica(r.presionDiastolica())
                        .spo2(r.spo2())
                        .temperatura(r.temperatura())
                        .dolor(r.dolor())
                        .gcs(r.gcs())
                        .build())
                .build();
    }

    private static EstadoClinico aEstado(String valor) {
        try {
            return EstadoClinico.valueOf(valor.trim().toUpperCase(Locale.ROOT));
        } catch (IllegalArgumentException e) {
            throw new DatosInvalidosException(List.of(new ErrorCampo("estado",
                    "valor no reconocido '%s'; valores permitidos: %s"
                            .formatted(valor, Arrays.toString(EstadoClinico.values())))));
        }
    }
}
