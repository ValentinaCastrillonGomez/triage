package co.com.vidacruz.triage.model.paciente;

import java.util.EnumSet;
import java.util.Set;

/**
 * Estados clínicos (RF-02) y su máquina de transiciones:
 * REGISTRADO -> EN_CONSULTA, REGISTRADO -> ALTA, EN_CONSULTA -> ALTA.
 */
public enum EstadoClinico {
    REGISTRADO,
    EN_CONSULTA,
    ALTA;

    public Set<EstadoClinico> transicionesPermitidas() {
        return switch (this) {
            case REGISTRADO -> EnumSet.of(EN_CONSULTA, ALTA);
            case EN_CONSULTA -> EnumSet.of(ALTA);
            case ALTA -> EnumSet.noneOf(EstadoClinico.class);
        };
    }

    public boolean puedeTransicionarA(EstadoClinico destino) {
        return destino != null && transicionesPermitidas().contains(destino);
    }

    public boolean esActivo() {
        return this != ALTA;
    }
}
