package co.com.vidacruz.triage.config;

import co.com.vidacruz.triage.model.gateways.AuditoriaRepository;
import co.com.vidacruz.triage.model.gateways.BandejaEventos;
import co.com.vidacruz.triage.model.gateways.BandejaEventosPendientes;
import co.com.vidacruz.triage.model.gateways.MetricasTriaje;
import co.com.vidacruz.triage.model.gateways.PacienteRepository;
import co.com.vidacruz.triage.model.gateways.PublicadorEventos;
import co.com.vidacruz.triage.model.gateways.ReporteOperacionRepository;
import co.com.vidacruz.triage.model.gateways.UnidadDeTrabajo;
import co.com.vidacruz.triage.model.triaje.ClasificadorTriaje;
import co.com.vidacruz.triage.model.triaje.PoliticaSla;
import co.com.vidacruz.triage.usecase.evento.PublicarEventosPendientesUseCase;
import co.com.vidacruz.triage.usecase.paciente.CambiarEstadoUseCase;
import co.com.vidacruz.triage.usecase.paciente.ConsultarPacienteUseCase;
import co.com.vidacruz.triage.usecase.paciente.RegistrarPacienteUseCase;
import co.com.vidacruz.triage.usecase.reporte.GenerarReporteOperacionUseCase;
import co.com.vidacruz.triage.usecase.sla.EscalarPacientesVencidosUseCase;
import org.springframework.boot.autoconfigure.condition.ConditionalOnMissingBean;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

import java.time.Clock;

/**
 * Registro explícito de los casos de uso como beans. El dominio no conoce Spring:
 * aquí se ensamblan los casos de uso con sus puertos (adaptadores de infraestructura).
 */
@Configuration
public class UseCasesConfig {

    @Bean
    @ConditionalOnMissingBean
    public Clock reloj() {
        return Clock.systemUTC();
    }

    @Bean
    public ClasificadorTriaje clasificadorTriaje(TriageProperties props) {
        return new ClasificadorTriaje(props.quejasAdministrativas());
    }

    @Bean
    public PoliticaSla politicaSla(TriageProperties props) {
        return new PoliticaSla(props.sla().minutos(), props.sla().factor());
    }

    @Bean
    public RegistrarPacienteUseCase registrarPacienteUseCase(PacienteRepository pacientes,
                                                             AuditoriaRepository auditoria,
                                                             BandejaEventos bandeja,
                                                             UnidadDeTrabajo unidadDeTrabajo,
                                                             ClasificadorTriaje clasificador,
                                                             PoliticaSla politicaSla,
                                                             MetricasTriaje metricas,
                                                             Clock reloj) {
        return new RegistrarPacienteUseCase(pacientes, auditoria, bandeja, unidadDeTrabajo, clasificador,
                politicaSla, metricas, reloj);
    }

    @Bean
    public CambiarEstadoUseCase cambiarEstadoUseCase(PacienteRepository pacientes,
                                                     AuditoriaRepository auditoria,
                                                     BandejaEventos bandeja,
                                                     UnidadDeTrabajo unidadDeTrabajo,
                                                     MetricasTriaje metricas,
                                                     Clock reloj) {
        return new CambiarEstadoUseCase(pacientes, auditoria, bandeja, unidadDeTrabajo, metricas, reloj);
    }

    @Bean
    public ConsultarPacienteUseCase consultarPacienteUseCase(PacienteRepository pacientes,
                                                             AuditoriaRepository auditoria) {
        return new ConsultarPacienteUseCase(pacientes, auditoria);
    }

    @Bean
    public EscalarPacientesVencidosUseCase escalarPacientesVencidosUseCase(PacienteRepository pacientes,
                                                                           AuditoriaRepository auditoria,
                                                                           BandejaEventos bandeja,
                                                                           UnidadDeTrabajo unidadDeTrabajo,
                                                                           PoliticaSla politicaSla,
                                                                           MetricasTriaje metricas,
                                                                           Clock reloj) {
        return new EscalarPacientesVencidosUseCase(pacientes, auditoria, bandeja, unidadDeTrabajo, politicaSla,
                metricas, reloj);
    }

    @Bean
    public GenerarReporteOperacionUseCase generarReporteOperacionUseCase(ReporteOperacionRepository reportes) {
        return new GenerarReporteOperacionUseCase(reportes);
    }

    @Bean
    public PublicarEventosPendientesUseCase publicarEventosPendientesUseCase(BandejaEventosPendientes bandeja,
                                                                             PublicadorEventos publicador,
                                                                             UnidadDeTrabajo unidadDeTrabajo) {
        return new PublicarEventosPendientesUseCase(bandeja, publicador, unidadDeTrabajo);
    }
}
