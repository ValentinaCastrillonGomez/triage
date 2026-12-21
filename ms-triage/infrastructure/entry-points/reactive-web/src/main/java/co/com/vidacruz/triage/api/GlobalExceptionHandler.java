package co.com.vidacruz.triage.api;

import co.com.vidacruz.triage.model.exceptions.DatosInvalidosException;
import co.com.vidacruz.triage.model.exceptions.ErrorCampo;
import co.com.vidacruz.triage.model.exceptions.PacienteNoEncontradoException;
import co.com.vidacruz.triage.model.exceptions.TransicionInvalidaException;
import lombok.extern.slf4j.Slf4j;
import org.springframework.core.Ordered;
import org.springframework.core.annotation.Order;
import org.springframework.core.codec.DecodingException;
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

/** Traduce las excepciones a respuestas RFC 7807 ({@code application/problem+json}). */
@Slf4j
@Order(Ordered.HIGHEST_PRECEDENCE)
@RestControllerAdvice
public class GlobalExceptionHandler {

    private static final String BASE_TIPO = "https://vidacruz.co/errores/";

    @ExceptionHandler(DatosInvalidosException.class)
    public ResponseEntity<ProblemDetail> datosInvalidos(DatosInvalidosException e) {
        return validacion(e.errores());
    }

    @ExceptionHandler(WebExchangeBindException.class)
    public ResponseEntity<ProblemDetail> camposFaltantes(WebExchangeBindException e) {
        List<ErrorCampo> errores = e.getFieldErrors().stream()
                .map(fe -> new ErrorCampo(fe.getField(), fe.getDefaultMessage()))
                .toList();
        return validacion(errores);
    }

    @ExceptionHandler(ServerWebInputException.class)
    public ResponseEntity<ProblemDetail> entradaIlegible(ServerWebInputException e) {
        String detalle = e.getCause() instanceof DecodingException
                ? "El cuerpo de la solicitud no es un JSON válido o tiene tipos de dato incorrectos"
                : e.getReason();
        return respuesta(HttpStatus.BAD_REQUEST, "solicitud-invalida", "Solicitud inválida", detalle);
    }

    @ExceptionHandler(PacienteNoEncontradoException.class)
    public ResponseEntity<ProblemDetail> noEncontrado(PacienteNoEncontradoException e) {
        return respuesta(HttpStatus.NOT_FOUND, "no-encontrado", "Paciente no encontrado", e.getMessage());
    }

    @ExceptionHandler(TransicionInvalidaException.class)
    public ResponseEntity<ProblemDetail> transicionInvalida(TransicionInvalidaException e) {
        return respuesta(HttpStatus.CONFLICT, "transicion-invalida", "Transición de estado inválida", e.getMessage());
    }

    @ExceptionHandler(ResponseStatusException.class)
    public ResponseEntity<ProblemDetail> estadoHttp(ResponseStatusException e) {
        HttpStatus status = HttpStatus.valueOf(e.getStatusCode().value());
        return respuesta(status, "http-" + status.value(), status.getReasonPhrase(), e.getReason());
    }

    @ExceptionHandler(Exception.class)
    public ResponseEntity<ProblemDetail> inesperado(Exception e) {
        log.error("Error no controlado", e);
        return respuesta(HttpStatus.INTERNAL_SERVER_ERROR, "error-interno", "Error interno",
                "Ocurrió un error inesperado. Si persiste, contacte a soporte.");
    }

    private ResponseEntity<ProblemDetail> validacion(List<ErrorCampo> errores) {
        ResponseEntity<ProblemDetail> r = respuesta(HttpStatus.BAD_REQUEST, "validacion", "Datos inválidos",
                errores.size() == 1
                        ? "Campo inválido: " + errores.getFirst().campo() + " " + errores.getFirst().mensaje()
                        : "Hay " + errores.size() + " campos inválidos");
        r.getBody().setProperty("errores", errores);
        return r;
    }

    private static ResponseEntity<ProblemDetail> respuesta(HttpStatus status, String tipo, String titulo,
                                                           String detalle) {
        ProblemDetail pd = ProblemDetail.forStatusAndDetail(status, detalle);
        pd.setType(URI.create(BASE_TIPO + tipo));
        pd.setTitle(titulo);
        return ResponseEntity.status(status).body(pd);
    }
}
