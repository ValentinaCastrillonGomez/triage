package co.com.vidacruz.triage.jobs;

import lombok.extern.slf4j.Slf4j;
import org.springframework.context.SmartLifecycle;
import reactor.core.Disposable;
import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;

import java.time.Duration;
import java.util.concurrent.atomic.AtomicReference;
import java.util.function.Supplier;

/**
 * Trabajo de fondo reactivo: cada {@code intervalo} ejecuta una tarea {@link Mono}.
 * <ul>
 *   <li>Si una ejecución sigue en curso cuando llega el siguiente tick, el tick se descarta
 *       ({@code onBackpressureDrop}); las ejecuciones nunca se solapan.</li>
 *   <li>Un error se registra y no detiene el trabajo.</li>
 *   <li>Arranca y se detiene con el ciclo de vida de Spring (apagado ordenado).</li>
 * </ul>
 */
@Slf4j
public abstract class TrabajoPeriodico implements SmartLifecycle {

    private final String nombre;
    private final Duration intervalo;
    private final AtomicReference<Disposable> suscripcion = new AtomicReference<>();

    protected TrabajoPeriodico(String nombre, Duration intervalo) {
        this.nombre = nombre;
        this.intervalo = intervalo;
    }

    protected abstract Mono<?> ejecutarCiclo();

    @Override
    public void start() {
        Supplier<Mono<?>> ciclo = () -> Mono.defer(this::ejecutarCiclo)
                .onErrorResume(e -> {
                    log.error("Error en el trabajo {}: {}", nombre, e.toString());
                    return Mono.empty();
                });
        Disposable d = Flux.interval(intervalo, intervalo)
                .onBackpressureDrop(tick -> log.debug("Trabajo {} ocupado; se omite el tick {}", nombre, tick))
                .concatMap(tick -> ciclo.get(), 0)
                .subscribe();
        suscripcion.set(d);
        log.info("Trabajo {} iniciado (intervalo {})", nombre, intervalo);
    }

    @Override
    public void stop() {
        Disposable d = suscripcion.getAndSet(null);
        if (d != null) {
            d.dispose();
            log.info("Trabajo {} detenido", nombre);
        }
    }

    @Override
    public boolean isRunning() {
        Disposable d = suscripcion.get();
        return d != null && !d.isDisposed();
    }
}
