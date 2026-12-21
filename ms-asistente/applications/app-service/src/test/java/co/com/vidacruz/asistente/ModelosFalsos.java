package co.com.vidacruz.asistente;

import org.springframework.ai.chat.messages.AssistantMessage;
import org.springframework.ai.chat.messages.Message;
import org.springframework.ai.chat.messages.MessageType;
import org.springframework.ai.chat.model.ChatModel;
import org.springframework.ai.chat.model.ChatResponse;
import org.springframework.ai.chat.model.Generation;
import org.springframework.ai.chat.prompt.Prompt;
import org.springframework.ai.document.Document;
import org.springframework.ai.embedding.Embedding;
import org.springframework.ai.embedding.EmbeddingModel;
import org.springframework.ai.embedding.EmbeddingRequest;
import org.springframework.ai.embedding.EmbeddingResponse;
import org.springframework.ai.retry.TransientAiException;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Primary;

import java.text.Normalizer;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Sustitutos del proveedor de IA para las pruebas:
 * <ul>
 *   <li>{@link EmbeddingsBolsaDePalabras}: embeddings deterministas (bolsa de palabras normalizada y hasheada),
 *       suficientes para que la recuperación por similitud sea realista sin red.</li>
 *   <li>{@link ChatFalso}: modelo de chat programable (responder citando F1, citar una fuente inexistente,
 *       declarar sin coincidencia o fallar).</li>
 * </ul>
 */
@TestConfiguration(proxyBeanMethods = false)
public class ModelosFalsos {

    @Bean
    @Primary
    EmbeddingsBolsaDePalabras embeddingsFalsos() {
        return new EmbeddingsBolsaDePalabras();
    }

    @Bean
    @Primary
    ChatFalso chatFalso() {
        return new ChatFalso();
    }

    public static class EmbeddingsBolsaDePalabras implements EmbeddingModel {

        private static final int DIMENSIONES = 512;
        private static final Set<String> VACIAS = Set.of("de", "la", "el", "en", "una", "un", "ante", "se", "que",
                "y", "o", "con", "del", "los", "las", "por", "para", "cual", "cuales", "son", "es", "cuando", "al",
                "si", "no", "hay", "mas", "sin", "tras", "a", "como", "seccion");

        static float[] vector(String texto) {
            float[] v = new float[DIMENSIONES];
            String normalizado = Normalizer.normalize(texto, Normalizer.Form.NFD).replaceAll("\\p{M}", "")
                    .toLowerCase(Locale.ROOT);
            for (String palabra : normalizado.split("[^a-z0-9]+")) {
                if (palabra.length() >= 3 && !VACIAS.contains(palabra)) {
                    String raiz = palabra.length() > 6 ? palabra.substring(0, 6) : palabra;
                    v[Math.floorMod(raiz.hashCode(), DIMENSIONES - 1)] += 1f;
                }
            }
            double norma = 0;
            for (float x : v) {
                norma += x * x;
            }
            if (norma == 0) {
                v[DIMENSIONES - 1] = 1f;
                return v;
            }
            for (int i = 0; i < v.length; i++) {
                v[i] = (float) (v[i] / Math.sqrt(norma));
            }
            return v;
        }

        @Override
        public EmbeddingResponse call(EmbeddingRequest request) {
            List<Embedding> embeddings = new ArrayList<>();
            for (int i = 0; i < request.getInstructions().size(); i++) {
                embeddings.add(new Embedding(vector(request.getInstructions().get(i)), i));
            }
            return new EmbeddingResponse(embeddings);
        }

        @Override
        public float[] embed(Document document) {
            return vector(document.getText());
        }
    }

    public static class ChatFalso implements ChatModel {

        public enum Modo { RESPONDER_CITANDO_F1, CITAR_FUENTE_INEXISTENTE, SIN_COINCIDENCIA, FALLAR }

        private static final Pattern F1 = Pattern.compile("\\[F1][^\\n]*\\n([^\\n]+)");

        private volatile Modo modo = Modo.RESPONDER_CITANDO_F1;
        private final AtomicInteger llamadas = new AtomicInteger();

        public void modo(Modo modo) {
            this.modo = modo;
        }

        public int llamadas() {
            return llamadas.get();
        }

        @Override
        public ChatResponse call(Prompt prompt) {
            llamadas.incrementAndGet();
            String usuario = prompt.getInstructions().stream()
                    .filter(m -> m.getMessageType() == MessageType.USER)
                    .map(Message::getText).findFirst().orElse("");
            String json = switch (modo) {
                case FALLAR -> throw new TransientAiException("503 Service Unavailable (simulado)");
                case SIN_COINCIDENCIA -> "{\"respuesta\":\"\",\"fuentes\":[],\"sinCoincidencia\":true}";
                case CITAR_FUENTE_INEXISTENTE ->
                        "{\"respuesta\":\"Administrar labetalol 20 mg IV\",\"fuentes\":[\"F9\"],\"sinCoincidencia\":false}";
                case RESPONDER_CITANDO_F1 -> {
                    Matcher m = F1.matcher(usuario);
                    String contenido = m.find() ? m.group(1).replace("\"", "'") : "";
                    yield "{\"respuesta\":\"" + contenido + "\",\"fuentes\":[\"F1\"],\"sinCoincidencia\":false}";
                }
            };
            return new ChatResponse(List.of(new Generation(new AssistantMessage(json))));
        }
    }
}
