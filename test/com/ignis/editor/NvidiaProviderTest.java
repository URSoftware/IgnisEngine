package com.ignis.editor;

import com.ignis.editor.fx.FxAiAssistantWindow;
import org.json.JSONObject;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class NvidiaProviderTest {

    @Test
    void catalogContainsVerifiedCodingModels() {
        assertTrue(NvidiaProvider.CODING_MODELS.size() >= 3);
        assertEquals("poolside/laguna-xs-2.1", NvidiaProvider.DEFAULT_MODEL);
        assertTrue(NvidiaProvider.CODING_MODELS.stream().anyMatch(m -> m.id.equals("poolside/laguna-xs-2.1")));
        assertTrue(NvidiaProvider.CODING_MODELS.stream().anyMatch(m -> m.id.equals("nvidia/nemotron-3.5-bolt-e4b")));
        assertTrue(NvidiaProvider.CODING_MODELS.stream()
                .anyMatch(m -> m.id.equals("nvidia/nemotron-3-nano-omni-30b-a3b-reasoning")));
        assertFalse(NvidiaProvider.CODING_MODELS.stream().anyMatch(m -> m.id.equals("bigcode/starcoder2-15b")));
    }

    @Test
    void parsesContentAndFallsBackToReasoningContent() {
        String normalJson = "{\"choices\":[{\"message\":{\"content\":\"public class Test {}\"}}]}";
        assertEquals("public class Test {}", NvidiaProvider.parseResponse(normalJson));

        String reasoningOnly = "{\"choices\":[{\"message\":{\"content\":null,\"reasoning_content\":\"Step 1: analyze\"}}]}";
        assertEquals("Step 1: analyze", NvidiaProvider.parseResponse(reasoningOnly));
    }

    @Test
    void buildsOpenAiCompatiblePayloadWithSystemAndHistory() {
        JSONObject payload = NvidiaProvider.buildChatPayload(
                "poolside/laguna-xs-2.1",
                "System rule",
                List.of(new NvidiaProvider.ChatMessage("user", "Hello")));
        assertEquals("poolside/laguna-xs-2.1", payload.getString("model"));
        assertEquals(2, payload.getJSONArray("messages").length());
        assertEquals("system", payload.getJSONArray("messages").getJSONObject(0).getString("role"));
        assertEquals("user", payload.getJSONArray("messages").getJSONObject(1).getString("role"));
    }

    @Test
    void rejectsMissingApiKeyAndExtractsJavaCode() {
        NvidiaProvider provider = new NvidiaProvider();
        assertThrows(IllegalArgumentException.class, () -> provider.callAPI("  ", "hi"));

        String markdown = "Explicacao:\n```java\npublic class Sample {\n}\n```";
        assertTrue(FxAiAssistantWindow.extractJavaCode(markdown).contains("public class Sample"));
    }
}
