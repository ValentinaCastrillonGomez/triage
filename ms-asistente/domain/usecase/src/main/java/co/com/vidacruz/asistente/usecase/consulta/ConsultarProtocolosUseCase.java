package co.com.vidacruz.asistente.usecase.consulta;

import co.com.vidacruz.asistente.model.consulta.GuardrailCitas;
import co.com.vidacruz.asistente.model.consulta.ReferenciaContexto;
import co.com.vidacruz.asistente.model.consulta.RespuestaAsistente;
import co.com.vidacruz.asistente.model.consulta.ResultadoConsulta;
import co.com.vidacruz.asistente.model.exceptions.AsistenteNoDisponibleException;
import co.com.vidacruz.asistente.model.exceptions.DatosInvalidosException;
import co.com.vidacruz.asistente.model.gateways.MetricasAsistente;
import co.com.vidacruz.asistente.model.gateways.ModeloLenguaje;
import co.com.vidacruz.asistente.model.gateways.RepositorioProtocolos;
import co.com.vidacruz.asistente.model.protocolo.FragmentoRecuperado;
import lombok.RequiredArgsConstructor;
import reactor.core.publisher.Mono;

import java.util.List;
import java.util.stream.IntStream;

/**
 * RF-04 A: consulta de protocolos con RAG y guardrails anti-alucinación (RN-05).
 * <ol>
 *   <li>Recupera fragmentos con similitud >= umbral. Si no hay ninguno, devuelve el aviso fijo
 *       <b>sin invocar al modelo</b>: no hay oportunidad de generar contenido clínico.</li>
 *   <li>Entrega los fragmentos al modelo etiquetados (F1, F2...) y le pide citar etiquetas.</li>
 *   <li>Valida las citas contra los fragmentos recuperados ({@link GuardrailCitas}).</li>
 * </ol>
 */
@RequiredArgsConstructor
public class ConsultarProtocolosUseCase {

    public static final int PREGUNTA_MIN = 5;
    public static final int PREGUNTA_MAX = 500;

    private final RepositorioProtocolos protocolos;
    private final ModeloLenguaje modelo;
    private final MetricasAsistente metricas;
    private final int maximoFragmentos;
    private final double umbralSimilitud;

    public Mono<RespuestaAsistente> ejecutar(String pregunta) {
        return Mono.fromCallable(() -> validar(pregunta))
                .flatMap(p -> protocolos.buscar(p, maximoFragmentos, umbralSimilitud).collectList()
                        .flatMap(fragmentos -> fragmentos.isEmpty()
                                ? Mono.just(RespuestaAsistente.sinProtocolo())
                                : redactar(p, fragmentos)))
                .doOnNext(r -> metricas.consultaResuelta(r.resultado()))
                .doOnError(AsistenteNoDisponibleException.class,
                        e -> metricas.consultaResuelta(ResultadoConsulta.DEGRADADA));
    }

    private Mono<RespuestaAsistente> redactar(String pregunta, List<FragmentoRecuperado> fragmentos) {
        List<ReferenciaContexto> contexto = IntStream.range(0, fragmentos.size())
                .mapToObj(i -> new ReferenciaContexto("F" + (i + 1), fragmentos.get(i).fragmento()))
                .toList();
        return modelo.redactar(pregunta, contexto)
                .map(borrador -> GuardrailCitas.validar(borrador, contexto))
                .defaultIfEmpty(RespuestaAsistente.sinProtocolo());
    }

    private static String validar(String pregunta) {
        String p = pregunta == null ? "" : pregunta.trim();
        if (p.length() < PREGUNTA_MIN || p.length() > PREGUNTA_MAX) {
            throw new DatosInvalidosException("pregunta",
                    "debe tener entre %d y %d caracteres".formatted(PREGUNTA_MIN, PREGUNTA_MAX));
        }
        return p;
    }
}
