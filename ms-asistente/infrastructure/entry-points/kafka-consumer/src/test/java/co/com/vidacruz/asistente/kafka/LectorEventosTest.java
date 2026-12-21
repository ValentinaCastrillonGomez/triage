package co.com.vidacruz.asistente.kafka;

import co.com.vidacruz.asistente.model.evento.EventoTriaje;
import co.com.vidacruz.asistente.model.evento.TipoEventoTriaje;
import co.com.vidacruz.asistente.model.urgencias.NivelTriaje;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class LectorEventosTest {

    private final LectorEventos lector = new LectorEventos(new ObjectMapper());

    @Test
    void leeElSobreDocumentado() {
        Optional<EventoTriaje> e = lector.leer("""
                {"eventId":"9bb12372-7d70-4d0a-b0a8-af4eea8075cf","eventType":"paciente_escalado","eventVersion":1,
                 "occurredAt":"2026-12-21T04:46:19.501916Z","source":"ms-triage",
                 "pacienteId":"a4e5d652-7169-4241-bd91-7358ecc76f6e",
                 "data":{"nivel":"CRITICO","slaMinutos":5,"minutosEsperando":0.6}}""");

        assertThat(e).hasValueSatisfying(ev -> {
            assertThat(ev.tipo()).isEqualTo(TipoEventoTriaje.PACIENTE_ESCALADO);
            assertThat(ev.nivel()).isEqualTo(NivelTriaje.CRITICO);
            assertThat(ev.entero("slaMinutos", 0)).isEqualTo(5);
            assertThat(ev.decimal("minutosEsperando", 0)).isEqualTo(0.6);
        });
    }

    @Test
    void tipoDesconocidoSeIgnora() {
        assertThat(lector.leer("{\"eventType\":\"paciente_trasladado\"}")).isEmpty();
    }

    @ParameterizedTest
    @ValueSource(strings = {
            "esto no es json",
            "[1,2]",
            "{\"eventType\":\"paciente_registrado\"}",
            "{\"eventId\":\"no-uuid\",\"eventType\":\"paciente_registrado\",\"pacienteId\":\"a4e5d652-7169-4241-bd91-7358ecc76f6e\",\"occurredAt\":\"2026-12-21T04:46:19Z\",\"data\":{\"nivel\":\"CRITICO\"}}",
            "{\"eventId\":\"9bb12372-7d70-4d0a-b0a8-af4eea8075cf\",\"eventType\":\"paciente_registrado\",\"pacienteId\":\"a4e5d652-7169-4241-bd91-7358ecc76f6e\",\"occurredAt\":\"2026-12-21T04:46:19Z\",\"data\":{\"nivel\":\"GRAVE\"}}"
    })
    void mensajesMalFormadosSonInvalidos(String json) {
        assertThatThrownBy(() -> lector.leer(json)).isInstanceOf(LectorEventos.EventoInvalidoException.class);
    }
}
