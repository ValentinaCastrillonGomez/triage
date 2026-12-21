package co.com.vidacruz.asistente.api.seguridad;

import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class RegistroApiKeysTest {

    @Test
    void validaClavesYAsignaRoles() {
        RegistroApiKeys r = new RegistroApiKeys(" clave-enfermeria:enfermeria , clave-admin:ADMIN,clave-admin-2:ADMIN ");

        assertThat(r.validar("clave-enfermeria")).hasValueSatisfying(c ->
                assertThat(c.autoridades()).extracting(Object::toString).containsExactly("ROLE_ENFERMERIA"));
        assertThat(r.validar("clave-admin-2")).isPresent();
        assertThat(r.validar("clave-otra")).isEmpty();
        assertThat(r.validar(null)).isEmpty();
        assertThat(r.validar("")).isEmpty();
    }

    @Test
    void elIdentificadorNoRevelaLaClave() {
        RegistroApiKeys r = new RegistroApiKeys("clave-secreta-1:MEDICO");
        assertThat(r.validar("clave-secreta-1")).hasValueSatisfying(c -> {
            assertThat(c.id()).startsWith("key-").hasSize(12).doesNotContain("secreta");
        });
    }

    @Test
    void sinConfiguracionNingunaClaveEsValida() {
        assertThat(new RegistroApiKeys("").validar("cualquier-cosa")).isEmpty();
        assertThat(new RegistroApiKeys(null).validar("cualquier-cosa")).isEmpty();
    }

    @Test
    void rechazaConfiguracionesInvalidas() {
        assertThatThrownBy(() -> new RegistroApiKeys("clave-sin-rol")).hasMessageContaining("sin rol");
        assertThatThrownBy(() -> new RegistroApiKeys("clave-larga:SUPERUSUARIO")).hasMessageContaining("Rol desconocido");
        assertThatThrownBy(() -> new RegistroApiKeys("corta:ADMIN")).hasMessageContaining("al menos 8");
    }
}
