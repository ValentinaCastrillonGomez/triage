package co.com.vidacruz.asistente.config;

import co.com.vidacruz.asistente.model.gateways.CanalAlertas;
import co.com.vidacruz.asistente.model.gateways.MetricasAsistente;
import co.com.vidacruz.asistente.model.gateways.ModeloLenguaje;
import co.com.vidacruz.asistente.model.gateways.NotificadorExterno;
import co.com.vidacruz.asistente.model.gateways.RegistroAlertas;
import co.com.vidacruz.asistente.model.gateways.RepositorioProtocolos;
import co.com.vidacruz.asistente.model.gateways.VistaUrgencias;
import co.com.vidacruz.asistente.usecase.alertas.NotificarEscalamientoUseCase;
import co.com.vidacruz.asistente.usecase.alertas.SuscribirAlertasUseCase;
import co.com.vidacruz.asistente.usecase.consulta.ConsultarProtocolosUseCase;
import co.com.vidacruz.asistente.usecase.urgencias.ActualizarVistaUrgenciasUseCase;
import co.com.vidacruz.asistente.usecase.urgencias.ConsultarEstadoUrgenciasUseCase;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

/**
 * Registro explícito de los casos de uso como beans. El dominio no conoce Spring:
 * aquí se ensamblan los casos de uso con sus puertos (adaptadores de infraestructura).
 */
@Configuration
public class UseCasesConfig {

    @Bean
    public ConsultarProtocolosUseCase consultarProtocolosUseCase(
            RepositorioProtocolos protocolos, ModeloLenguaje modelo, MetricasAsistente metricas,
            @Value("${asistente.rag.max-fragmentos:4}") int maxFragmentos,
            @Value("${asistente.rag.umbral-similitud:0.70}") double umbral) {
        return new ConsultarProtocolosUseCase(protocolos, modelo, metricas, maxFragmentos, umbral);
    }

    @Bean
    public ActualizarVistaUrgenciasUseCase actualizarVistaUrgenciasUseCase(VistaUrgencias vista) {
        return new ActualizarVistaUrgenciasUseCase(vista);
    }

    @Bean
    public ConsultarEstadoUrgenciasUseCase consultarEstadoUrgenciasUseCase(VistaUrgencias vista) {
        return new ConsultarEstadoUrgenciasUseCase(vista);
    }

    @Bean
    public NotificarEscalamientoUseCase notificarEscalamientoUseCase(RegistroAlertas registro, CanalAlertas canal,
                                                                     NotificadorExterno externo,
                                                                     MetricasAsistente metricas) {
        return new NotificarEscalamientoUseCase(registro, canal, externo, metricas);
    }

    @Bean
    public SuscribirAlertasUseCase suscribirAlertasUseCase(RegistroAlertas registro, CanalAlertas canal) {
        return new SuscribirAlertasUseCase(registro, canal);
    }
}
