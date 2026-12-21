package co.com.vidacruz.asistente.model.gateways;

import co.com.vidacruz.asistente.model.consulta.BorradorRespuesta;
import co.com.vidacruz.asistente.model.consulta.ReferenciaContexto;
import reactor.core.publisher.Mono;

import java.util.List;

/** Modelo de lenguaje que redacta una respuesta usando solo el contexto entregado. */
public interface ModeloLenguaje {

    /** Falla con {@code AsistenteNoDisponibleException} si el proveedor no está disponible. */
    Mono<BorradorRespuesta> redactar(String pregunta, List<ReferenciaContexto> contexto);
}
