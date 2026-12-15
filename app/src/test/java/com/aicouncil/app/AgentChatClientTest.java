package com.aicouncil.app;

import okhttp3.mockwebserver.Dispatcher;
import okhttp3.mockwebserver.MockResponse;
import okhttp3.mockwebserver.MockWebServer;
import okhttp3.mockwebserver.RecordedRequest;
import org.json.JSONArray;
import org.json.JSONObject;
import org.junit.After;
import org.junit.Before;
import org.junit.Test;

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

    private MockWebServer server;
    private final List<String> bodies = new CopyOnWriteArrayList<String>();
    private final List<String> authHeaders = new CopyOnWriteArrayList<String>();
    private final ArrayDeque<Object[]> script = new ArrayDeque<Object[]>();
    private String endpoint;

    @Before
    public void startServer() throws Exception {
        server = new MockWebServer();
        server.setDispatcher(new Dispatcher() {
            @Override public MockResponse dispatch(RecordedRequest request) {
                bodies.add(request.getBody().readUtf8());
                authHeaders.add(String.valueOf(request.getHeader("Authorization")));
                Object[] step;
                synchronized (script) { step = script.isEmpty() ? new Object[]{200, OK_BODY} : script.poll(); }
                return new MockResponse().setResponseCode((Integer) step[0])
                        .setHeader("Content-Type", "application/json")
                        .setBody((String) step[1]);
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
    public void reportsCompletionTokenUsageWhenProviderReturnsIt() throws Exception {
        JSONObject usage = new JSONObject();
        usage.put("prompt_tokens", 12);
        usage.put("completion_tokens", 37);
        JSONObject response = responseWithUsage(usage);
        enqueue(200, response.toString());

        AgentChatClient.Reply reply = new AgentChatClient().chat(endpoint, body(), "m", "", false, NEVER);

        assertTrue(reply.usageReported);
        assertEquals(37, reply.completionTokens);
        assertTrue(reply.requestMayHaveBeenProcessed);
    }

    @Test
    public void acceptsOutputTokensUsageWhenCompletionTokensIsMissingOrNull() throws Exception {
        JSONObject usage = new JSONObject();
        usage.put("completion_tokens", JSONObject.NULL);
        usage.put("output_tokens", "19");
        enqueue(200, responseWithUsage(usage).toString());

        AgentChatClient.Reply reply = new AgentChatClient().chat(endpoint, body(), "m", "", false, NEVER);

        assertTrue(reply.usageReported);
        assertEquals(19, reply.completionTokens);
    }

    @Test
    public void retriesWithMaxCompletionTokensWhenProviderRejectsMaxTokens() throws Exception {
        JSONObject error = new JSONObject();
        error.put("error", new JSONObject().put("message", "max_tokens is not supported; use max_completion_tokens"));
        enqueue(400, error.toString());
        enqueue(200, OK_BODY);
        JSONObject request = body();
        request.put("max_tokens", 256);

        AgentChatClient.Reply reply = new AgentChatClient().chat(endpoint, request, "m", "", false, NEVER);

        assertNotNull(reply.message);
        assertEquals(2, bodies.size());
        assertEquals(256, new JSONObject(bodies.get(0)).getInt("max_tokens"));
        assertFalse(new JSONObject(bodies.get(1)).has("max_tokens"));
        assertEquals(256, new JSONObject(bodies.get(1)).getInt("max_completion_tokens"));
    }

    @Test
    public void doesNotRetryServerErrorsThatMayHaveConsumedTokens() throws Exception {
        JSONObject error = new JSONObject();
        error.put("error", new JSONObject().put("message", "temporary failure"));
        enqueue(500, error.toString());

        AgentChatClient.Reply reply = new AgentChatClient().chat(endpoint, body(), "m", "", false, NEVER);

        assertFalse(reply.error.isEmpty());
        assertTrue(reply.requestMayHaveBeenProcessed);
        assertEquals(1, bodies.size());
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

    private static JSONObject responseWithUsage(JSONObject usage) throws Exception {
        JSONObject message = new JSONObject();
        message.put("role", "assistant");
        message.put("content", "pong");
        JSONObject choice = new JSONObject();
        choice.put("message", message);
        choice.put("finish_reason", "stop");
        JSONArray choices = new JSONArray().put(choice);
        JSONObject response = new JSONObject();
        response.put("choices", choices);
        response.put("usage", usage);
        return response;
    }

    private static JSONObject body() throws Exception {
        JSONObject body = new JSONObject();
        body.put("model", "m");
        body.put("messages", new JSONArray());
        return body;
    }

}