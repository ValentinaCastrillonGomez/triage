package co.com.vidacruz.asistente;

import reactor.blockhound.BlockHound;
import reactor.blockhound.integration.BlockHoundIntegration;

/**
 * Excepciones de BlockHound, que blockhound-junit-platform carga vía ServiceLoader.
 * En Linux, SecureRandom (UUID.randomUUID) lee /dev/urandom con FileInputStream. BlockHound lo reporta como
 * bloqueante, pero /dev/urandom nunca bloquea. En Windows no se ve porque se usa la API criptográfica del SO.
 */
public class PermisosBlockHound implements BlockHoundIntegration {

    @Override
    public void applyTo(BlockHound.Builder builder) {
        builder.allowBlockingCallsInside("java.security.SecureRandom", "nextBytes");
    }
}
