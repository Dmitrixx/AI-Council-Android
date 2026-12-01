package com.aicouncil.app;

import okhttp3.mockwebserver.Dispatcher;
import okhttp3.mockwebserver.MockResponse;
import okhttp3.mockwebserver.MockWebServer;
import okhttp3.mockwebserver.RecordedRequest;
import org.json.JSONObject;
import org.junit.After;
import org.junit.Before;
import org.junit.Test;

 import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

/**
 * Форма запроса агента: temperature и tool_choice по умолчанию не отправляются — часть моделей
 * и локальных серверов отклоняет нестандартные значения этих полей (HTTP 400).
 */
public class AgentRequestShapeTest {
    private static final ChatCompletionsClient.Cancellation NEVER = new ChatCompletionsClient.Cancellation() {
        @Override public boolean isCancelled() { return false; }
    };

    private MockWebServer server;
    private final List<String> bodies = new CopyOnWriteArrayList<String>();
    private String endpoint;

    @Before
    public void startServer() throws Exception {
        server = new MockWebServer();
        server.setDispatcher(new Dispatcher() {
            @Override public MockResponse dispatch(RecordedRequest request) {
                bodies.add(request.getBody().readUtf8());
                return new MockResponse().setResponseCode(200)
                        .setHeader("Content-Type", "application/json")
                        .setBody("{\"choices\":[{\"message\":{\"role\":\"assistant\",\"content\":\"ok\"}}]}");
            }
        });
        server.start();
        endpoint = server.url("/v1").newBuilder().host("127.0.0.1").build().toString();
    }

    @After
    public void stopServer() throws Exception {
        if (server != null) server.shutdown();
    }

    @Test
    public void temperatureAndToolChoiceAreOmittedByDefault() throws Exception {
        run(new AgentLoopEngine.Config());

        JSONObject sent = new JSONObject(bodies.get(0));
        assertFalse(sent.has("temperature"));
        assertFalse(sent.has("tool_choice"));
        assertTrue(sent.has("tools"));
        assertEquals("test-model", sent.getString("model"));
    }

    @Test
    public void temperatureIsSentWhenExplicitlyConfigured() throws Exception {
        AgentLoopEngine.Config cfg = new AgentLoopEngine.Config();
        cfg.temperature = 0.5;
        run(cfg);

        assertEquals(0.5, new JSONObject(bodies.get(0)).getDouble("temperature"), 1e-9);
    }

    private void run(AgentLoopEngine.Config cfg) {
        cfg.endpoint = endpoint;
        cfg.model = "test-model";
        cfg.sendAuthorization = false;
        ToolRegistry registry = new ToolRegistry();
        registry.register(BuiltinTools.calculator());
        new AgentLoopEngine(new AgentChatClient(), registry).run(cfg, "x", NEVER, null, null);
    }

}