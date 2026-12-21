package co.com.vidacruz.asistente.ia;

import co.com.vidacruz.asistente.model.exceptions.AsistenteNoDisponibleException;
import co.com.vidacruz.asistente.model.gateways.RepositorioProtocolos;
import co.com.vidacruz.asistente.model.protocolo.FragmentoProtocolo;
import co.com.vidacruz.asistente.model.protocolo.FragmentoRecuperado;
import jakarta.annotation.PreDestroy;
import lombok.extern.slf4j.Slf4j;
import org.springframework.ai.document.Document;
import org.springframework.ai.embedding.EmbeddingModel;
import org.springframework.ai.vectorstore.SearchRequest;
import org.springframework.ai.vectorstore.SimpleVectorStore;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.context.event.ApplicationReadyEvent;
import org.springframework.context.event.EventListener;
import org.springframework.core.io.Resource;
import org.springframework.core.io.support.PathMatchingResourcePatternResolver;
import org.springframework.stereotype.Component;
import reactor.core.Disposable;
import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;
import reactor.core.scheduler.Schedulers;
import reactor.util.retry.Retry;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicReference;

/**
 * Índice vectorial en memoria del corpus oficial ({@code SimpleVectorStore}).
 * <p>
 * Se construye al arrancar, en segundo plano y con reintentos (el proveedor de embeddings puede no estar
 * disponible aún). Mientras no esté listo, el health {@code corpus} reporta DOWN y la readiness no pasa a UP.
 */
@Slf4j
@Component
public class IndiceProtocolos implements RepositorioProtocolos {

    private final EmbeddingModel embeddingModel;
    private final ResilienciaLlm resiliencia;
    private final String ubicacionCorpus;
    private final AtomicReference<Indice> indice = new AtomicReference<>();
    private final AtomicReference<Disposable> indexacion = new AtomicReference<>();

    private record Indice(SimpleVectorStore store, Map<String, FragmentoProtocolo> fragmentos) {
    }

    public IndiceProtocolos(EmbeddingModel embeddingModel, ResilienciaLlm resiliencia,
                            @Value("${asistente.rag.corpus:classpath:corpus/*.md}") String ubicacionCorpus) {
        this.embeddingModel = embeddingModel;
        this.resiliencia = resiliencia;
        this.ubicacionCorpus = ubicacionCorpus;
    }

    @EventListener(ApplicationReadyEvent.class)
    public void indexarAlArrancar() {
        indexacion.set(Mono.fromCallable(this::construir)
                .subscribeOn(Schedulers.boundedElastic())
                .doOnError(e -> log.warn("No se pudo indexar el corpus (se reintentará): {}", e.toString()))
                .retryWhen(Retry.backoff(Long.MAX_VALUE, Duration.ofSeconds(2)).maxBackoff(Duration.ofMinutes(1)))
                .subscribe(i -> {
                    indice.set(i);
                    log.info("Corpus indexado: {} fragmentos de {}", i.fragmentos().size(), ubicacionCorpus);
                }));
    }

    public boolean estaListo() {
        return indice.get() != null;
    }

    public int cantidadFragmentos() {
        Indice i = indice.get();
        return i == null ? 0 : i.fragmentos().size();
    }

    @Override
    public Flux<FragmentoRecuperado> buscar(String pregunta, int maximo, double umbral) {
        Indice actual = indice.get();
        if (actual == null) {
            return Flux.error(new AsistenteNoDisponibleException("El índice de protocolos aún no está disponible"));
        }
        SearchRequest solicitud = SearchRequest.builder().query(pregunta).topK(maximo).similarityThreshold(umbral)
                .build();
        return resiliencia.ejecutar("embedding", () -> actual.store().similaritySearch(solicitud))
                .flatMapMany(Flux::fromIterable)
                .map(doc -> new FragmentoRecuperado(actual.fragmentos().get(doc.getId()),
                        doc.getScore() == null ? 0 : doc.getScore()))
                .filter(f -> f.fragmento() != null)
                .doOnNext(f -> log.debug("Recuperado {} (similitud {})", f.fragmento().id(),
                        String.format(Locale.ROOT, "%.3f", f.similitud())));
    }

    /** Lee el corpus, lo fragmenta y lo embebe. Bloqueante: solo se invoca en {@code boundedElastic}. */
    private Indice construir() throws IOException {
        Resource[] recursos = new PathMatchingResourcePatternResolver().getResources(ubicacionCorpus);
        List<FragmentoProtocolo> fragmentos = new ArrayList<>();
        for (Resource recurso : recursos) {
            String markdown = recurso.getContentAsString(StandardCharsets.UTF_8);
            fragmentos.addAll(CorpusProtocolos.fragmentar(markdown, Objects.toString(recurso.getFilename())));
        }
        if (fragmentos.isEmpty()) {
            throw new IllegalStateException("No se encontraron protocolos en " + ubicacionCorpus);
        }
        List<Document> documentos = fragmentos.stream()
                .map(f -> Document.builder()
                        .id(UUID.nameUUIDFromBytes(f.id().getBytes(StandardCharsets.UTF_8)).toString())
                        .text(CorpusProtocolos.textoIndexable(f))
                        .metadata(Map.of("fragmentoId", f.id(), "protocolo", f.protocolo(), "seccion", f.seccion()))
                        .build())
                .toList();
        SimpleVectorStore store = SimpleVectorStore.builder(embeddingModel).build();
        store.add(documentos);
        Map<String, FragmentoProtocolo> porDocumento = new HashMap<>();
        for (int i = 0; i < documentos.size(); i++) {
            porDocumento.put(documentos.get(i).getId(), fragmentos.get(i));
        }
        return new Indice(store, Map.copyOf(porDocumento));
    }

    @PreDestroy
    void detener() {
        Disposable d = indexacion.get();
        if (d != null) {
            d.dispose();
        }
    }
}
