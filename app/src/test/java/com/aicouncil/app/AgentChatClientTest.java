package com.aicouncil.app;

import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpHandler;
import com.sun.net.httpserver.HttpServer;
import org.json.JSONArray;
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
import java.util.ArrayDeque;
import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

/**
 * Тесты AgentChatClient: повтор при 429, отсутствие повтора при 401, заголовок Authorization,
 * stream=false, запрет удалённого HTTP. Запуск: ./gradlew testDebugUnitTest
 */
public class AgentChatClientTest {
    private static final ChatCompletionsClient.Cancellation NEVER = new ChatCompletionsClient.Cancellation() {
        @Override public boolean isCancelled() { return false; }
    };
    private static final String OK_BODY = "{\"choices\":[{\"message\":{\"role\":\"assistant\",\"content\":\"pong\"},\"finish_reason\":\"stop\"}]}";

    private HttpServer server;
    private final List<String> bodies = new CopyOnWriteArrayList<String>();
    private final List<String> authHeaders = new CopyOnWriteArrayList<String>();
    private final ArrayDeque<Object[]> script = new ArrayDeque<Object[]>();
    private String endpoint;

    @Before
    public void startServer() throws Exception {
        server = HttpServer.create(new InetSocketAddress(InetAddress.getByName("127.0.0.1"), 0), 0);
        server.createContext("/v1/chat/completions", new HttpHandler() {
            @Override public void handle(HttpExchange exchange) throws IOException {
                bodies.add(readAll(exchange.getRequestBody()));
                authHeaders.add(String.valueOf(exchange.getRequestHeaders().getFirst("Authorization")));
                Object[] step;
                synchronized (script) { step = script.isEmpty() ? new Object[]{200, OK_BODY} : script.poll(); }
                byte[] bytes = ((String) step[1]).getBytes(StandardCharsets.UTF_8);
                exchange.getResponseHeaders().add("Content-Type", "application/json");
                exchange.sendResponseHeaders((Integer) step[0], bytes.length);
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
    public void retriesOnRateLimitThenSucceeds() throws Exception {
        enqueue(429, "{}");
        enqueue(200, OK_BODY);

        AgentChatClient.Reply reply = new AgentChatClient().chat(endpoint, body(), "m", "", false, NEVER);

        assertEquals("", reply.error);
        assertNotNull(reply.message);
        assertEquals("pong", reply.message.getString("content"));
        assertEquals("stop", reply.finishReason);
        assertEquals(2, bodies.size());
    }

    @Test
    public void doesNotRetryOnUnauthorized() throws Exception {
        enqueue(401, "{\"error\":{\"message\":\"bad key\"}}");

        AgentChatClient.Reply reply = new AgentChatClient().chat(endpoint, body(), "m", "k", true, NEVER);

        assertNull(reply.message);
        assertFalse(reply.error.isEmpty());
        assertFalse(reply.cancelled);
        assertEquals(1, bodies.size());
    }

    @Test
    public void authorizationHeaderOnlyWhenRequested() throws Exception {
        new AgentChatClient().chat(endpoint, body(), "m", "k-123", true, NEVER);
        new AgentChatClient().chat(endpoint, body(), "m", "k-123", false, NEVER);

        assertEquals("Bearer k-123", authHeaders.get(0));
        assertEquals("null", authHeaders.get(1));
    }

    @Test
    public void requestIsNotStreamed() throws Exception {
        new AgentChatClient().chat(endpoint, body(), "m", "", false, NEVER);

        JSONObject sent = new JSONObject(bodies.get(0));
        assertFalse(sent.getBoolean("stream"));
        assertEquals("m", sent.getString("model"));
    }

    @Test
    public void remoteHttpEndpointIsRejectedWithoutNetworkCall() throws Exception {
        AgentChatClient.Reply reply = new AgentChatClient().chat("http://example.com/v1", body(), "m", "k", true, NEVER);

        assertNull(reply.message);
        assertTrue(reply.error.contains("HTTPS"));
        assertEquals(0, bodies.size());
    }

    @Test
    public void cancelledBeforeSendReturnsCancelled() throws Exception {
        AgentChatClient.Reply reply = new AgentChatClient().chat(endpoint, body(), "m", "", false,
                new ChatCompletionsClient.Cancellation() {
                    @Override public boolean isCancelled() { return true; }
                });

        assertTrue(reply.cancelled);
        assertEquals(0, bodies.size());
    }

    // ---------- вспомогательное ----------

    private void enqueue(int status, String json) {
        synchronized (script) { script.add(new Object[]{status, json}); }
    }

    private static JSONObject body() throws Exception {
        JSONObject body = new JSONObject();
        body.put("model", "m");
        body.put("messages", new JSONArray());
        return body;
    }

    private static String readAll(InputStream input) throws IOException {
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        byte[] buffer = new byte[4096];
        int count;
        while ((count = input.read(buffer)) != -1) out.write(buffer, 0, count);
        return new String(out.toByteArray(), StandardCharsets.UTF_8);
    }
}
