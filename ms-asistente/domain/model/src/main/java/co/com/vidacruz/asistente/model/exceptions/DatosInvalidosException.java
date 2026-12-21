package co.com.vidacruz.asistente.model.exceptions;

public class DatosInvalidosException extends RuntimeException {

    private final String campo;

    public DatosInvalidosException(String campo, String mensaje) {
        super(campo + " " + mensaje);
        this.campo = campo;
    }

    public String campo() {
        return campo;
    }
}
