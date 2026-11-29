package com.aicouncil.app;

import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpHandler;
import com.sun.net.httpserver.HttpServer;
import org.json.JSONObject;
import org.junit.After;
import org.junit.Before;
import org.junit.Test;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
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

    private HttpServer server;
    private final List<String> bodies = new CopyOnWriteArrayList<String>();
    private String endpoint;

    @Before
    public void startServer() throws Exception {
        server = HttpServer.create(new InetSocketAddress(InetAddress.getByName("127.0.0.1"), 0), 0);
        server.createContext("/v1/chat/completions", new HttpHandler() {
            @Override public void handle(HttpExchange exchange) throws IOException {
                bodies.add(readAll(exchange.getRequestBody()));
                byte[] bytes = "{\"choices\":[{\"message\":{\"role\":\"assistant\",\"content\":\"ok\"}}]}"
                        .getBytes(StandardCharsets.UTF_8);
                exchange.getResponseHeaders().add("Content-Type", "application/json");
                exchange.sendResponseHeaders(200, bytes.length);
                exchange.getResponseBody().write(bytes);
                exchange.close();
            }
        });
        server.start();
        endpoint = "http://127.0.0.1:" + server.getAddress().getPort() + "/v1";
    }

    @After
    public void stopServer() {
        if (server != null) server.stop(0);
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

    private static String readAll(InputStream input) throws IOException {
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        byte[] buffer = new byte[4096];
        int count;
        while ((count = input.read(buffer)) != -1) out.write(buffer, 0, count);
        return new String(out.toByteArray(), StandardCharsets.UTF_8);
    }
}
