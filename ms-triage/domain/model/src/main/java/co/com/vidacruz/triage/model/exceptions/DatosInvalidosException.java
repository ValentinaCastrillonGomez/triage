package co.com.vidacruz.triage.model.exceptions;

import java.util.List;
import java.util.stream.Collectors;

public class DatosInvalidosException extends RuntimeException {

    private final transient List<ErrorCampo> errores;

    public DatosInvalidosException(List<ErrorCampo> errores) {
        super(errores.stream().map(e -> e.campo() + ": " + e.mensaje()).collect(Collectors.joining("; ")));
        this.errores = List.copyOf(errores);
    }

    public List<ErrorCampo> errores() {
        return errores;
    }
}
