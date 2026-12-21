package co.com.vidacruz.asistente.model.gateways;

import co.com.vidacruz.asistente.model.consulta.ResultadoConsulta;
import co.com.vidacruz.asistente.model.urgencias.NivelTriaje;

public interface MetricasAsistente {

    void consultaResuelta(ResultadoConsulta resultado);

    void alertaEmitida(NivelTriaje nivel);
}
