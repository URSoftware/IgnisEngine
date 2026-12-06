package com.ignis.editor;

import com.ignis.core.IgnisLogger;

import org.json.JSONArray;
import org.json.JSONObject;

import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Duration;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

/**
 * Implementacao de {@link AIServiceProvider} para as APIs da NVIDIA NIM
 * (endpoint compativel com OpenAI em {@code integrate.api.nvidia.com}).
 *
 * <p>Inclui catalogo dos melhores modelos ativos de programacao e raciocinio,
 * consulta dinamica de modelos ({@code /v1/models}), chat multi-turno e fallback
 * automatico entre {@code content} e {@code reasoning_content}.</p>
 */
public class NvidiaProvider implements AIServiceProvider {

    public static final String BASE_URL = "https://integrate.api.nvidia.com/v1";
    private static final String ENDPOINT = BASE_URL + "/chat/completions";
    private static final String MODELS_ENDPOINT = BASE_URL + "/models";
    public static final String DEFAULT_MODEL = "poolside/laguna-xs-2.1";
    private static final int DEFAULT_MAX_TOKENS = 4096;

    /** Metadados de um modelo recomendado da NVIDIA NIM. */
    public static final class ModelInfo {
        public final String id;
        public final String label;
        public final String description;

        public ModelInfo(String id, String label, String description) {
            this.id = id;
            this.label = label;
            this.description = description;
        }

        @Override
        public String toString() {
            return id + " (" + label + ")";
        }
    }

    /** Mensagem de historico para chamadas multi-turno. */
    public static final class ChatMessage {
        public final String role;
        public final String content;

        public ChatMessage(String role, String content) {
            this.role = role;
            this.content = content;
        }
    }

    /** Catalogo curado de modelos ativos verificados para programacao na NVIDIA NIM. */
    public static final List<ModelInfo> CODING_MODELS;

    static {
        List<ModelInfo> list = new ArrayList<>();
        list.add(new ModelInfo("poolside/laguna-xs-2.1", "Padrao - Codigo ultra-rapido",
                "Especialista em codigo Java/C#, baixa latencia"));
        list.add(new ModelInfo("nvidia/nemotron-3.5-bolt-e4b", "Rapido - Refatoracao e duvidas",
                "Respostas rapidas para explicacao e ajustes curtos"));
        list.add(new ModelInfo("nvidia/nemotron-3-nano-omni-30b-a3b-reasoning", "Raciocinio + Codigo",
                "Bom equilibrio entre analise logica e implementacao"));
        list.add(new ModelInfo("nvidia/nemotron-3.5-lightning-30b-a3b", "Arquitetura e Scripts",
                "Modelo 30B rapido para scripts maiores e depuracao"));
        list.add(new ModelInfo("nvidia/nemotron-3.5-super-vl-120b-a12b", "Complexo 120B",
                "Alta capacidade para revisoes e logica complexa"));
        list.add(new ModelInfo("moonshotai/kimi-k3.1-pro", "Contexto longo",
                "Indicado para leitura de arquivos e scripts extensos"));
        list.add(new ModelInfo("mistralai/mistral-large-4-1t-a52b", "Flagship",
                "Modelo de grande porte para tarefas exigentes"));
        list.add(new ModelInfo("bigcode/starcoder2-15b", "Geracao de codigo",
                "Focado em completacao e sintaxe direta"));
        CODING_MODELS = Collections.unmodifiableList(list);
    }

    private static final HttpClient SHARED_CLIENT = HttpClient.newBuilder()
            .connectTimeout(Duration.ofSeconds(15))
            .build();

    private final String defaultModel;

    public NvidiaProvider() {
        this(DEFAULT_MODEL);
    }

    public NvidiaProvider(String model) {
        this.defaultModel = (model == null || model.trim().isEmpty()) ? DEFAULT_MODEL : model.trim();
    }

    @Override
    public String getName() {
        return "NVIDIA";
    }

    @Override
    public String callAPI(String apiKey, String prompt) throws Exception {
        return callChat(apiKey, defaultModel, null, Collections.singletonList(new ChatMessage("user", prompt)));
    }

    /**
     * Executa chamada de chat OpenAI-compatível na NVIDIA NIM com suporte a system prompt e historico.
     */
    public String callChat(String apiKey, String modelOverride, String systemPrompt, List<ChatMessage> history)
            throws Exception {
        if (apiKey == null || apiKey.trim().isEmpty()) {
            throw new IllegalArgumentException("Chave da API NVIDIA NIM nao configurada.");
        }
        String chosenModel = (modelOverride == null || modelOverride.trim().isEmpty())
                ? defaultModel
                : modelOverride.trim();

        JSONObject body = buildChatPayload(chosenModel, systemPrompt, history);
        HttpRequest request = HttpRequest.newBuilder()
                .uri(URI.create(ENDPOINT))
                .timeout(Duration.ofSeconds(60))
                .header("Content-Type", "application/json")
                .header("Accept", "application/json")
                .header("Authorization", "Bearer " + apiKey.trim())
                .POST(HttpRequest.BodyPublishers.ofString(body.toString()))
                .build();

        HttpResponse<String> response = SHARED_CLIENT.send(request, HttpResponse.BodyHandlers.ofString());
        if (response.statusCode() == 200) {
            return parseResponse(response.body());
        }
        String friendly = formatHttpError(response.statusCode(), chosenModel, response.body());
        IgnisLogger.error("[NVIDIA] " + friendly);
        throw new IllegalStateException(friendly);
    }

    /** Consulta a lista viva de modelos disponiveis para a chave informada. */
    public List<String> listAvailableModels(String apiKey) throws Exception {
        if (apiKey == null || apiKey.trim().isEmpty()) {
            throw new IllegalArgumentException("Chave da API NVIDIA NIM nao configurada.");
        }
        HttpRequest request = HttpRequest.newBuilder()
                .uri(URI.create(MODELS_ENDPOINT))
                .timeout(Duration.ofSeconds(20))
                .header("Accept", "application/json")
                .header("Authorization", "Bearer " + apiKey.trim())
                .GET()
                .build();
        HttpResponse<String> response = SHARED_CLIENT.send(request, HttpResponse.BodyHandlers.ofString());
        if (response.statusCode() != 200) {
            throw new IllegalStateException(formatHttpError(response.statusCode(), "models", response.body()));
        }
        JSONObject root = new JSONObject(response.body());
        JSONArray data = root.optJSONArray("data");
        List<String> ids = new ArrayList<>();
        if (data != null) {
            for (int i = 0; i < data.length(); i++) {
                JSONObject item = data.optJSONObject(i);
                if (item != null) {
                    String id = item.optString("id", "").trim();
                    if (!id.isEmpty()) ids.add(id);
                }
            }
        }
        Collections.sort(ids);
        return ids;
    }

    static JSONObject buildChatPayload(String model, String systemPrompt, List<ChatMessage> history) {
        JSONObject body = new JSONObject();
        body.put("model", model);
        body.put("temperature", 0.2);
        body.put("max_tokens", DEFAULT_MAX_TOKENS);
        body.put("stream", false);

        JSONArray messages = new JSONArray();
        if (systemPrompt != null && !systemPrompt.trim().isEmpty()) {
            messages.put(new JSONObject().put("role", "system").put("content", systemPrompt.trim()));
        }
        if (history != null) {
            for (ChatMessage msg : history) {
                if (msg != null && msg.content != null && !msg.content.trim().isEmpty()) {
                    messages.put(new JSONObject()
                            .put("role", msg.role != null ? msg.role : "user")
                            .put("content", msg.content));
                }
            }
        }
        body.put("messages", messages);
        return body;
    }

    static String parseResponse(String json) {
        try {
            JSONObject obj = new JSONObject(json);
            if (obj.has("error")) {
                return "Erro da API NVIDIA: " + obj.get("error").toString();
            }
            JSONArray choices = obj.optJSONArray("choices");
            if (choices != null && choices.length() > 0) {
                JSONObject message = choices.getJSONObject(0).optJSONObject("message");
                if (message != null) {
                    String content = message.isNull("content") ? null : message.optString("content", null);
                    if (content != null && !content.trim().isEmpty()) {
                        return content.trim();
                    }
                    String reasoning = message.isNull("reasoning_content")
                            ? null : message.optString("reasoning_content", null);
                    if (reasoning != null && !reasoning.trim().isEmpty()) {
                        return reasoning.trim();
                    }
                }
            }
            return "Formato de resposta inesperado:\n\n" + json;
        } catch (Exception e) {
            return "Erro ao interpretar resposta: " + e.getMessage();
        }
    }

    private static String formatHttpError(int status, String model, String body) {
        switch (status) {
            case 401:
            case 403:
                return "HTTP " + status + ": chave da API NVIDIA NIM invalida ou sem permissao.";
            case 404:
            case 410:
                return "HTTP " + status + ": modelo '" + model + "' indisponivel ou descontinuado na NVIDIA NIM.";
            case 429:
                return "HTTP 429: limite de requisicoes atingido na NVIDIA NIM. Aguarde alguns segundos.";
            case 503:
                return "HTTP 503: modelo '" + model + "' temporariamente sobrecarregado na NVIDIA NIM.";
            default:
                String snippet = (body == null) ? "" : body.trim();
                if (snippet.length() > 300) snippet = snippet.substring(0, 300) + "...";
                return "Erro HTTP " + status + " na API NVIDIA NIM: " + snippet;
        }
    }
}
