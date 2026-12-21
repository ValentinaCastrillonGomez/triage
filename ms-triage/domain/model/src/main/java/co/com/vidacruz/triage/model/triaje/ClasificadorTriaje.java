package co.com.vidacruz.triage.model.triaje;

import co.com.vidacruz.triage.model.paciente.NivelTriaje;
import co.com.vidacruz.triage.model.paciente.SignosVitales;

import java.text.Normalizer;
import java.util.List;
import java.util.Locale;
import java.util.Objects;
import java.util.regex.Pattern;

/**
 * Regla RN-01: clasificación por nivel de triaje.
 * <p>
 * Se evalúan los niveles en orden de gravedad (del 1 al 3); el primero que se cumple determina
 * la clasificación, de modo que siempre rige el nivel más grave. Si no se cumple ninguno,
 * el paciente es nivel 4, salvo que su queja principal sea administrativa (nivel 5).
 */
public final class ClasificadorTriaje {

    private static final Pattern DIACRITICOS = Pattern.compile("\\p{M}+");
    private static final Pattern ESPACIOS = Pattern.compile("\\s+");

    private final List<String> quejasAdministrativas;

    public ClasificadorTriaje(List<String> quejasAdministrativas) {
        this.quejasAdministrativas = quejasAdministrativas.stream()
                .filter(Objects::nonNull)
                .map(ClasificadorTriaje::normalizar)
                .filter(q -> !q.isEmpty())
                .toList();
    }

    public NivelTriaje clasificar(SignosVitales s, String quejaPrincipal) {
        if (esCritico(s)) {
            return NivelTriaje.CRITICO;
        }
        if (esUrgente(s)) {
            return NivelTriaje.URGENTE;
        }
        if (esUrgente2(s)) {
            return NivelTriaje.URGENTE_2;
        }
        return esQuejaAdministrativa(quejaPrincipal) ? NivelTriaje.NO_URGENTE_2 : NivelTriaje.NO_URGENTE;
    }

    /** Nivel 1: {@code FC < 40, FC > 120, SpO2 < 90, sistólica < 90 o GCS <= 8}. */
    private static boolean esCritico(SignosVitales s) {
        return s.frecuenciaCardiaca() < 40 || s.frecuenciaCardiaca() > 120
                || s.spo2() < 90
                || s.presionSistolica() < 90
                || s.gcs() <= 8;
    }

    /** Nivel 2: {@code 90 <= SpO2 <= 93, 90 <= sistólica <= 100, T >= 38.5 o 9 <= GCS <= 13}. */
    private static boolean esUrgente(SignosVitales s) {
        return entre(s.spo2(), 90, 93)
                || entre(s.presionSistolica(), 90, 100)
                || s.temperatura() >= 38.5
                || entre(s.gcs(), 9, 13);
    }

    /** Nivel 3: {@code 90 <= FC <= 120, 38.0 <= T < 38.5 o dolor >= 7}. */
    private static boolean esUrgente2(SignosVitales s) {
        return entre(s.frecuenciaCardiaca(), 90, 120)
                || (s.temperatura() >= 38.0 && s.temperatura() < 38.5)
                || s.dolor() >= 7;
    }

    /**
     * Una queja es administrativa si, normalizada (minúsculas, sin tildes, espacios colapsados),
     * es igual a alguna de las frases configuradas. No basta con que la contenga: "seguimiento de
     * herida infectada" es una queja clínica y no debe bajar al nivel 5.
     */
    public boolean esQuejaAdministrativa(String quejaPrincipal) {
        if (quejaPrincipal == null || quejaPrincipal.isBlank()) {
            return false;
        }
        String queja = normalizar(quejaPrincipal);
        return quejasAdministrativas.stream().anyMatch(queja::equals);
    }

    static String normalizar(String texto) {
        String sinTildes = DIACRITICOS.matcher(Normalizer.normalize(texto, Normalizer.Form.NFD)).replaceAll("");
        return ESPACIOS.matcher(sinTildes.toLowerCase(Locale.ROOT)).replaceAll(" ").trim();
    }

    private static boolean entre(int valor, int min, int max) {
        return valor >= min && valor <= max;
    }
}
