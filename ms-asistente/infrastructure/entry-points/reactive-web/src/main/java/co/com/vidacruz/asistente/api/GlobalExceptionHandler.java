package co.com.vidacruz.asistente.api;

import co.com.vidacruz.asistente.model.exceptions.AsistenteNoDisponibleException;
import co.com.vidacruz.asistente.model.exceptions.DatosInvalidosException;
import lombok.extern.slf4j.Slf4j;
import org.springframework.core.Ordered;
import org.springframework.core.annotation.Order;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.ProblemDetail;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;
import org.springframework.web.bind.support.WebExchangeBindException;
import org.springframework.web.server.ResponseStatusException;
import org.springframework.web.server.ServerWebInputException;

import java.net.URI;
import java.util.List;
import java.util.Map;

/** Respuestas RFC 7807. El modo degradado del LLM responde 503 con {@code Retry-After}. */
@Slf4j
@Order(Ordered.HIGHEST_PRECEDENCE)
@RestControllerAdvice
public class GlobalExceptionHandler {

    private static final String BASE_TIPO = "https://vidacruz.co/errores/";
    static final String MENSAJE_DEGRADADO = "El proveedor de IA no está disponible en este momento. "
            + "Consulte los protocolos impresos de la sala o intente de nuevo en unos minutos.";

    @ExceptionHandler(AsistenteNoDisponibleException.class)
    public ResponseEntity<ProblemDetail> degradado(AsistenteNoDisponibleException e) {
        ProblemDetail pd = problema(HttpStatus.SERVICE_UNAVAILABLE, "asistente-degradado",
                "Asistente en modo degradado", MENSAJE_DEGRADADO);
        return ResponseEntity.status(HttpStatus.SERVICE_UNAVAILABLE).header(HttpHeaders.RETRY_AFTER, "30").body(pd);
    }

    @ExceptionHandler(DatosInvalidosException.class)
    public ResponseEntity<ProblemDetail> datosInvalidos(DatosInvalidosException e) {
        return validacion(List.of(Map.of("campo", e.campo(), "mensaje", e.getMessage())));
    }

    @ExceptionHandler(WebExchangeBindException.class)
    public ResponseEntity<ProblemDetail> camposFaltantes(WebExchangeBindException e) {
        return validacion(e.getFieldErrors().stream()
                .map(fe -> Map.of("campo", fe.getField(), "mensaje", fe.getField() + " " + fe.getDefaultMessage()))
                .toList());
    }

    @ExceptionHandler(ServerWebInputException.class)
    public ResponseEntity<ProblemDetail> entradaIlegible(ServerWebInputException e) {
        return ResponseEntity.badRequest().body(problema(HttpStatus.BAD_REQUEST, "solicitud-invalida",
                "Solicitud inválida", "El cuerpo de la solicitud no es un JSON válido"));
    }

    @ExceptionHandler(ResponseStatusException.class)
    public ResponseEntity<ProblemDetail> estadoHttp(ResponseStatusException e) {
        HttpStatus status = HttpStatus.valueOf(e.getStatusCode().value());
        return ResponseEntity.status(status).body(problema(status, "http-" + status.value(),
                status.getReasonPhrase(), e.getReason()));
    }

    @ExceptionHandler(Exception.class)
    public ResponseEntity<ProblemDetail> inesperado(Exception e) {
        log.error("Error no controlado", e);
        return ResponseEntity.internalServerError().body(problema(HttpStatus.INTERNAL_SERVER_ERROR, "error-interno",
                "Error interno", "Ocurrió un error inesperado."));
    }

    private static ResponseEntity<ProblemDetail> validacion(List<Map<String, String>> errores) {
        ProblemDetail pd = problema(HttpStatus.BAD_REQUEST, "validacion", "Datos inválidos",
                errores.isEmpty() ? "Datos inválidos" : errores.getFirst().get("mensaje"));
        pd.setProperty("errores", errores);
        return ResponseEntity.badRequest().body(pd);
    }

    private static ProblemDetail problema(HttpStatus status, String tipo, String titulo, String detalle) {
        ProblemDetail pd = ProblemDetail.forStatusAndDetail(status, detalle);
        pd.setType(URI.create(BASE_TIPO + tipo));
        pd.setTitle(titulo);
        return pd;
    }
}
