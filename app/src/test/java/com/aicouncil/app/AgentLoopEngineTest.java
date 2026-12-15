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
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;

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

    private MockWebServer server;
    private final List<String> requests = new CopyOnWriteArrayList<String>();
    private final ArrayDeque<String> responses = new ArrayDeque<String>();
    private String endpoint;

    @Before
    public void startServer() throws Exception {
        server = new MockWebServer();
        server.setDispatcher(new Dispatcher() {
            @Override public MockResponse dispatch(RecordedRequest request) {
                requests.add(request.getBody().readUtf8());
                String reply;
                synchronized (responses) {
                    reply = responses.isEmpty()
                            ? "{\"choices\":[{\"message\":{\"role\":\"assistant\",\"content\":\"UNEXPECTED REQUEST\"}}]}"
                            : responses.poll();
                }
                return new MockResponse().setResponseCode(200)
                        .setHeader("Content-Type", "application/json")
                        .setBody(reply);
            }
        });
        server.start();
        endpoint = server.url("/v1").newBuilder().host("127.0.0.1").build().toString();
    }

    @After
    public void stopServer() throws Exception {
        if (server != null) server.shutdown();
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
    public void resumedPendingToolBatchExecutesOnlyMissingCallsAtOriginalStep() throws Exception {
        CountingTool tool = new CountingTool("count", false);
        ToolRegistry registry = new ToolRegistry();
        registry.register(tool);
        enqueue(toolCalls(new String[]{"c1", "c2"}, "count",
                new String[]{"{\"x\":1}", "{\"x\":2}"}));

        AtomicReference<String> saved = new AtomicReference<String>("");
        AtomicBoolean stopAfterFirstTool = new AtomicBoolean(false);
        AgentLoopEngine.Listener interruptingListener = new AgentLoopEngine.Listener() {
            @Override public void onStep(int step, int maxSteps) { }
            @Override public void onToolCall(String name, String arguments) { }
            @Override public void onToolResult(String name, String output, boolean error) { }
            @Override public void onConversationUpdated(String json) {
                saved.set(json);
                try {
                    JSONArray messages = new JSONArray(json);
                    JSONObject last = messages.optJSONObject(messages.length() - 1);
                    if (last != null && "tool".equals(last.optString("role"))) stopAfterFirstTool.set(true);
                } catch (Exception invalid) {
                    throw new IllegalStateException(invalid);
                }
            }
        };

        AgentLoopEngine.Result interrupted = engine(registry).run(
                config(5), "resume test",
                new ChatCompletionsClient.Cancellation() {
                    @Override public boolean isCancelled() { return stopAfterFirstTool.get(); }
                },
                interruptingListener, null);

        assertTrue(interrupted.cancelled);
        assertEquals(1, tool.runs.get());
        assertTrue(saved.get().contains("\"tool_call_id\":\"c1\""));

        AgentLoopEngine.Config resumedConfig = config(5);
        resumedConfig.conversationJson = saved.get();
        enqueue(finalAnswer("resumed"));
        List<Integer> resumedSteps = new ArrayList<Integer>();
        AgentLoopEngine.Listener resumeListener = new AgentLoopEngine.Listener() {
            @Override public void onStep(int step, int maxSteps) { resumedSteps.add(step); }
            @Override public void onToolCall(String name, String arguments) { }
            @Override public void onToolResult(String name, String output, boolean error) { }
        };

        AgentLoopEngine.Result resumed = engine(registry).run(
                resumedConfig, "resume test", NEVER, resumeListener, null);

        assertEquals("resumed", resumed.text);
        assertEquals(2, tool.runs.get());
        assertEquals(Arrays.asList(1, 2), resumedSteps);
        assertEquals(2, requests.size());
        JSONArray restoredMessages = new JSONObject(requests.get(1)).getJSONArray("messages");
        int toolResponses = 0;
        for (int i = 0; i < restoredMessages.length(); i++) {
            if ("tool".equals(restoredMessages.getJSONObject(i).optString("role"))) toolResponses++;
        }
        assertEquals(2, toolResponses);
    }

    @Test
    public void completedFinalAnswerIsReturnedFromSnapshotWithoutAnotherRequest() throws Exception {
        enqueue(finalAnswer("already finished"));
        AtomicReference<String> saved = new AtomicReference<String>("");
        AgentLoopEngine.Listener listener = new AgentLoopEngine.Listener() {
            @Override public void onStep(int step, int maxSteps) { }
            @Override public void onToolCall(String name, String arguments) { }
            @Override public void onToolResult(String name, String output, boolean error) { }
            @Override public void onConversationUpdated(String json) { saved.set(json); }
        };

        AgentLoopEngine.Result first = engine(new ToolRegistry()).run(
                config(5), "cached answer", NEVER, listener, null);
        AgentLoopEngine.Config resumedConfig = config(5);
        resumedConfig.conversationJson = saved.get();
        AgentLoopEngine.Result resumed = engine(new ToolRegistry()).run(
                resumedConfig, "cached answer", NEVER, null, null);

        assertEquals("already finished", first.text);
        assertEquals(first.text, resumed.text);
        assertEquals(1, requests.size());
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
    public void outputTokenBudgetIsSentAndSettledFromProviderUsage() throws Exception {
        JSONObject usage = new JSONObject();
        usage.put("completion_tokens", 23);
        enqueue(finalAnswerWithUsage("budgeted", usage));
        AtomicInteger reserved = new AtomicInteger();
        AtomicInteger settled = new AtomicInteger(-1);
        AgentLoopEngine.TokenBudgetController budget = new AgentLoopEngine.TokenBudgetController() {
            @Override public int reserve(int requestedTokens) {
                reserved.set(requestedTokens);
                return requestedTokens;
            }
            @Override public void settle(int amount, int actual, boolean usageReported,
                                         boolean requestMayHaveBeenProcessed) {
                assertEquals(1024, amount);
                assertTrue(usageReported);
                assertTrue(requestMayHaveBeenProcessed);
                settled.set(actual);
            }
            @Override public long remaining() { return 16_384L - Math.max(0, settled.get()); }
        };

        AgentLoopEngine.Result result = engine(new ToolRegistry()).run(
                config(5), "token budget", NEVER, null, null, budget);

        assertEquals("budgeted", result.text);
        assertEquals(1024, new JSONObject(requests.get(0)).getInt("max_tokens"));
        assertEquals(1024, reserved.get());
        assertEquals(23, settled.get());
    }

    @Test
    public void exhaustedOutputTokenBudgetDoesNotSendAnotherModelRequest() throws Exception {
        AgentLoopEngine.TokenBudgetController budget = new AgentLoopEngine.TokenBudgetController() {
            @Override public int reserve(int requestedTokens) { fail("reserve must not occur when no budget remains"); return 0; }
            @Override public void settle(int amount, int actual, boolean usageReported,
                                         boolean requestMayHaveBeenProcessed) { fail("no request to settle"); }
            @Override public long remaining() { return 0L; }
        };

        AgentLoopEngine.Result result = engine(new ToolRegistry()).run(
                config(5), "exhausted budget", NEVER, null, null, budget);

        assertEquals(0, requests.size());
        assertTrue(result.text.contains("Лимит выходных токенов исчерпан"));
        assertEquals("", result.error);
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

    private static String finalAnswerWithUsage(String text, JSONObject usage) throws Exception {
        JSONObject message = new JSONObject();
        message.put("role", "assistant");
        message.put("content", text);
        JSONObject response = new JSONObject(wrap(message, "stop"));
        response.put("usage", usage);
        return response.toString();
    }

    private static String finalAnswer(String text) throws Exception {
        JSONObject message = new JSONObject();
        message.put("role", "assistant");
        message.put("content", text);
        return wrap(message, "stop");
    }

    private static String toolCalls(String[] ids, String name, String[] arguments) throws Exception {
        if (ids.length != arguments.length) throw new IllegalArgumentException("ids/arguments mismatch");
        JSONArray calls = new JSONArray();
        for (int i = 0; i < ids.length; i++) {
            JSONObject function = new JSONObject();
            function.put("name", name);
            function.put("arguments", arguments[i]);
            JSONObject call = new JSONObject();
            call.put("id", ids[i]);
            call.put("type", "function");
            call.put("function", function);
            calls.put(call);
        }
        JSONObject message = new JSONObject();
        message.put("role", "assistant");
        message.put("content", JSONObject.NULL);
        message.put("tool_calls", calls);
        return wrap(message, "tool_calls");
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
