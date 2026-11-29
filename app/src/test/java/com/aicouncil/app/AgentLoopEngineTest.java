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
import java.util.concurrent.atomic.AtomicInteger;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;
import static org.junit.Assert.fail;

/**
 * Сквозные тесты агентного цикла: настоящий AgentChatClient (OkHttp) ходит на локальный
 * HTTP-сервер со скриптовыми ответами. Запуск: ./gradlew testDebugUnitTest
 */
public class AgentLoopEngineTest {
    private static final ChatCompletionsClient.Cancellation NEVER = new ChatCompletionsClient.Cancellation() {
        @Override public boolean isCancelled() { return false; }
    };

    private HttpServer server;
    private final List<String> requests = new CopyOnWriteArrayList<String>();
    private final ArrayDeque<String> responses = new ArrayDeque<String>();
    private String endpoint;

    @Before
    public void startServer() throws Exception {
        server = HttpServer.create(new InetSocketAddress(InetAddress.getByName("127.0.0.1"), 0), 0);
        server.createContext("/v1/chat/completions", new HttpHandler() {
            @Override public void handle(HttpExchange exchange) throws IOException {
                requests.add(readAll(exchange.getRequestBody()));
                String reply;
                synchronized (responses) {
                    reply = responses.isEmpty()
                            ? "{\"choices\":[{\"message\":{\"role\":\"assistant\",\"content\":\"UNEXPECTED REQUEST\"}}]}"
                            : responses.poll();
                }
                byte[] bytes = reply.getBytes(StandardCharsets.UTF_8);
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

    // ---------- цикл ----------

    @Test
    public void finalAnswerWithoutTools() throws Exception {
        enqueue(finalAnswer("привет"));
        ToolRegistry registry = new ToolRegistry();
        registry.register(BuiltinTools.calculator());

        AgentLoopEngine.Result result = engine(registry).run(config(5), "скажи привет", NEVER, null, null);

        assertEquals("привет", result.text);
        assertEquals("", result.error);
        assertEquals(1, result.steps);
        assertFalse(result.stoppedByStepLimit);
        assertEquals(1, requests.size());
        JSONArray tools = new JSONObject(requests.get(0)).getJSONArray("tools");
        assertEquals("calculate", tools.getJSONObject(0).getJSONObject("function").getString("name"));
    }

    @Test
    public void toolCallRoundTripUsesCalculatorAndMarksResultUntrusted() throws Exception {
        enqueue(toolCall("c1", "calculate", "{\"expression\":\"2+3*4\"}"));
        enqueue(finalAnswer("Ответ: 14"));
        ToolRegistry registry = new ToolRegistry();
        registry.register(BuiltinTools.calculator());

        AgentLoopEngine.Result result = engine(registry).run(config(5), "посчитай", NEVER, null, null);

        assertEquals("Ответ: 14", result.text);
        assertEquals(2, requests.size());
        JSONObject toolMessage = lastMessage(1);
        assertEquals("tool", toolMessage.getString("role"));
        assertEquals("c1", toolMessage.getString("tool_call_id"));
        assertTrue(toolMessage.getString("content").startsWith("[ДАННЫЕ ИНСТРУМЕНТА"));
        assertTrue(toolMessage.getString("content").endsWith("14"));
    }

    @Test
    public void unknownToolIsReportedToModel() throws Exception {
        enqueue(toolCall("c1", "nope", "{}"));
        enqueue(finalAnswer("ок"));
        AgentLoopEngine.Result result = engine(new ToolRegistry()).run(config(5), "x", NEVER, null, null);

        assertEquals("ок", result.text);
        assertTrue(lastMessage(1).getString("content").contains("неизвестный инструмент"));
    }

    @Test
    public void deniedConfirmationDoesNotExecuteTool() throws Exception {
        CountingTool tool = new CountingTool("danger", true);
        enqueue(toolCall("c1", "danger", "{\"x\":1}"));
        enqueue(finalAnswer("хорошо"));
        ToolRegistry registry = new ToolRegistry();
        registry.register(tool);

        engine(registry).run(config(5), "x", NEVER, null, new AgentLoopEngine.ConfirmationHandler() {
            @Override public boolean confirm(String toolName, String argumentsJson) { return false; }
        });

        assertEquals(0, tool.runs.get());
        assertTrue(lastMessage(1).getString("content").contains("не разрешил"));
    }

    @Test
    public void missingConfirmationHandlerBlocksDangerousTool() throws Exception {
        CountingTool tool = new CountingTool("danger", true);
        enqueue(toolCall("c1", "danger", "{}"));
        enqueue(finalAnswer("хорошо"));
        ToolRegistry registry = new ToolRegistry();
        registry.register(tool);

        engine(registry).run(config(5), "x", NEVER, null, null);

        assertEquals(0, tool.runs.get());
    }

    @Test
    public void allowedConfirmationExecutesTool() throws Exception {
        CountingTool tool = new CountingTool("danger", true);
        enqueue(toolCall("c1", "danger", "{}"));
        enqueue(finalAnswer("готово"));
        ToolRegistry registry = new ToolRegistry();
        registry.register(tool);

        engine(registry).run(config(5), "x", NEVER, null, new AgentLoopEngine.ConfirmationHandler() {
            @Override public boolean confirm(String toolName, String argumentsJson) { return true; }
        });

        assertEquals(1, tool.runs.get());
    }

    @Test
    public void identicalRepeatedCallIsNotExecutedTwice() throws Exception {
        CountingTool tool = new CountingTool("count", false);
        enqueue(toolCall("c1", "count", "{\"x\":1}"));
        enqueue(toolCall("c2", "count", "{\"x\":1}"));
        enqueue(finalAnswer("итог"));
        ToolRegistry registry = new ToolRegistry();
        registry.register(tool);

        AgentLoopEngine.Result result = engine(registry).run(config(5), "x", NEVER, null, null);

        assertEquals("итог", result.text);
        assertEquals(1, tool.runs.get());
        assertTrue(lastMessage(2).getString("content").contains("уже выполнялся"));
    }

    @Test
    public void stepLimitForcesFinalAnswerWithoutTools() throws Exception {
        enqueue(toolCall("c1", "calculate", "{\"expression\":\"1+1\"}"));
        enqueue(toolCall("c2", "calculate", "{\"expression\":\"2+2\"}"));
        enqueue(finalAnswer("итог по данным"));
        ToolRegistry registry = new ToolRegistry();
        registry.register(BuiltinTools.calculator());

        AgentLoopEngine.Result result = engine(registry).run(config(2), "x", NEVER, null, null);

        assertTrue(result.stoppedByStepLimit);
        assertEquals("итог по данным", result.text);
        assertEquals(3, requests.size());
        assertTrue(new JSONObject(requests.get(0)).has("tools"));
        assertFalse(new JSONObject(requests.get(2)).has("tools"));
    }

    @Test
    public void cancellationStopsBeforeFirstRequest() throws Exception {
        ToolRegistry registry = new ToolRegistry();
        AgentLoopEngine.Result result = engine(registry).run(config(5), "x", new ChatCompletionsClient.Cancellation() {
            @Override public boolean isCancelled() { return true; }
        }, null, null);

        assertTrue(result.cancelled);
        assertEquals(0, requests.size());
    }

    // ---------- реестр ----------

    @Test
    public void registryRejectsInvalidToolName() throws Exception {
        try {
            new ToolRegistry().register(new CountingTool("bad name!", false));
            fail("expected IllegalArgumentException");
        } catch (IllegalArgumentException expected) {
            // ok
        }
    }

    @Test
    public void registryUnregistersByPrefix() throws Exception {
        ToolRegistry registry = new ToolRegistry();
        registry.register(new CountingTool("mcp_a_one", false));
        registry.register(new CountingTool("mcp_a_two", false));
        registry.register(new CountingTool("keep", false));
        registry.unregisterPrefix("mcp_a_");
        assertEquals(1, registry.size());
    }

    // ---------- калькулятор ----------

    @Test
    public void calculatorHandlesPrecedenceAndPower() throws Exception {
        assertEquals("14", calc("2+3*4"));
        assertEquals("9", calc("(1+2)*3"));
        assertEquals("512", calc("2^3^2"));
        assertEquals("2.5", calc("10/4"));
        assertEquals("-5", calc("-(2+3)"));
        assertEquals("2.5", calc("1,5+1"));
        assertEquals("100", calc("50*2"));
    }

    @Test
    public void calculatorRejectsBadInput() throws Exception {
        assertTrue(calc("1/0").contains("деление на ноль"));
        assertTrue(calc("2+*3").startsWith("Ошибка"));
        assertTrue(calc("1.2.3").startsWith("Ошибка"));
        assertTrue(calc("").startsWith("Ошибка"));
        assertTrue(calc("9^9^9^9").startsWith("Ошибка"));
    }

    // ---------- вспомогательное ----------

    private static String calc(String expression) throws Exception {
        JSONObject args = new JSONObject();
        args.put("expression", expression);
        return BuiltinTools.calculator().execute(args, NEVER);
    }

    private void enqueue(String json) {
        synchronized (responses) { responses.add(json); }
    }

    private AgentLoopEngine engine(ToolRegistry registry) {
        return new AgentLoopEngine(new AgentChatClient(), registry);
    }

    private AgentLoopEngine.Config config(int maxSteps) {
        AgentLoopEngine.Config cfg = new AgentLoopEngine.Config();
        cfg.endpoint = endpoint;
        cfg.model = "test-model";
        cfg.apiKey = "";
        cfg.sendAuthorization = false;
        cfg.maxSteps = maxSteps;
        return cfg;
    }

    /** Последнее сообщение в messages запроса с индексом requestIndex. */
    private JSONObject lastMessage(int requestIndex) throws Exception {
        JSONArray messages = new JSONObject(requests.get(requestIndex)).getJSONArray("messages");
        return messages.getJSONObject(messages.length() - 1);
    }

    private static String finalAnswer(String text) throws Exception {
        JSONObject message = new JSONObject();
        message.put("role", "assistant");
        message.put("content", text);
        return wrap(message, "stop");
    }

    private static String toolCall(String id, String name, String arguments) throws Exception {
        JSONObject function = new JSONObject();
        function.put("name", name);
        function.put("arguments", arguments);
        JSONObject call = new JSONObject();
        call.put("id", id);
        call.put("type", "function");
        call.put("function", function);
        JSONArray calls = new JSONArray();
        calls.put(call);
        JSONObject message = new JSONObject();
        message.put("role", "assistant");
        message.put("content", JSONObject.NULL);
        message.put("tool_calls", calls);
        return wrap(message, "tool_calls");
    }

    private static String wrap(JSONObject message, String finishReason) throws Exception {
        JSONObject choice = new JSONObject();
        choice.put("message", message);
        choice.put("finish_reason", finishReason);
        JSONArray choices = new JSONArray();
        choices.put(choice);
        JSONObject root = new JSONObject();
        root.put("choices", choices);
        return root.toString();
    }

    private static String readAll(InputStream input) throws IOException {
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        byte[] buffer = new byte[4096];
        int count;
        while ((count = input.read(buffer)) != -1) out.write(buffer, 0, count);
        return new String(out.toByteArray(), StandardCharsets.UTF_8);
    }

    private static final class CountingTool implements Tool {
        final AtomicInteger runs = new AtomicInteger();
        private final String name;
        private final boolean confirm;

        CountingTool(String name, boolean confirm) {
            this.name = name;
            this.confirm = confirm;
        }

        @Override public String name() { return name; }
        @Override public String description() { return "test tool"; }
        @Override public JSONObject inputSchema() { return new JSONObject(); }
        @Override public boolean requiresConfirmation() { return confirm; }
        @Override public String execute(JSONObject arguments, ChatCompletionsClient.Cancellation cancellation) {
            runs.incrementAndGet();
            return "done";
        }
    }
}
