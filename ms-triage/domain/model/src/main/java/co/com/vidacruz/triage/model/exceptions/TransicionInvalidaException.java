package co.com.vidacruz.triage.model.exceptions;

import co.com.vidacruz.triage.model.paciente.EstadoClinico;

public class TransicionInvalidaException extends RuntimeException {

    public TransicionInvalidaException(EstadoClinico actual, EstadoClinico destino) {
        super(mensaje(actual, destino));
    }

    public TransicionInvalidaException(String mensaje) {
        super(mensaje);
    }

    private static String mensaje(EstadoClinico actual, EstadoClinico destino) {
        String permitidas = actual.transicionesPermitidas().isEmpty()
                ? "ninguna (estado final)"
                : actual.transicionesPermitidas().toString();
        return "No se puede pasar de %s a %s. Transiciones permitidas desde %s: %s"
                .formatted(actual, destino, actual, permitidas);
    }
}
