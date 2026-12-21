package co.com.vidacruz.asistente.redis;

import org.springframework.beans.factory.config.BeanPostProcessor;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.data.redis.connection.lettuce.LettuceConnectionFactory;

@Configuration(proxyBeanMethods = false)
public class RedisConfig {

    /**
     * Spring Data Redis establece la conexión compartida de forma bloqueante la primera vez que se usa.
     * Si eso ocurre dentro de una petición, bloquea el event loop (lo detectó BlockHound en las pruebas).
     * Con inicialización ansiosa la conexión se abre al arrancar, en el hilo principal.
     */
    @Bean
    static BeanPostProcessor conexionRedisAnsiosa() {
        return new BeanPostProcessor() {
            @Override
            public Object postProcessBeforeInitialization(Object bean, String nombre) {
                if (bean instanceof LettuceConnectionFactory factory) {
                    factory.setEagerInitialization(true);
                }
                return bean;
            }
        };
    }
}
