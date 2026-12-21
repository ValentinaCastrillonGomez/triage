package co.com.vidacruz.triage.model.gateways;

import co.com.vidacruz.triage.model.paciente.EstadoClinico;
import co.com.vidacruz.triage.model.paciente.NivelTriaje;

/** Métricas de negocio del triaje. Se registran después de confirmar la transacción. */
public interface MetricasTriaje {

    void pacienteClasificado(NivelTriaje nivel);

    void pacienteEscalado(NivelTriaje nivel);

    void cambioDeEstado(EstadoClinico destino);
}
