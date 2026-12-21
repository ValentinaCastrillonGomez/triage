package co.com.vidacruz.asistente.model.exceptions;

/** El proveedor de IA (o el índice del corpus) no está disponible: modo degradado. */
public class AsistenteNoDisponibleException extends RuntimeException {

    public AsistenteNoDisponibleException(String mensaje, Throwable causa) {
        super(mensaje, causa);
    }

    public AsistenteNoDisponibleException(String mensaje) {
        super(mensaje);
    }
}
