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

import java.io.IOException;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CopyOnWriteArrayList;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertTrue;
import static org.junit.Assert.fail;

/**
 * Тесты McpClient против локального MCP-сервера (JSON-RPC по HTTP, ответ tools/list через SSE).
 * Запуск: ./gradlew testDebugUnitTest
 */
public class McpClientTest {
    private static final ChatCompletionsClient.Cancellation NEVER = new ChatCompletionsClient.Cancellation() {
        @Override public boolean isCancelled() { return false; }
    };

    private MockWebServer server;
    /** Каждый вызов: method|Authorization|Mcp-Session-Id. */
    private final List<String> seen = new CopyOnWriteArrayList<String>();
    private String url;
    private volatile boolean wrongResponseId;

    @Before
    public void startServer() throws Exception {
        server = new MockWebServer();
        server.setDispatcher(new Dispatcher() {
            @Override public MockResponse dispatch(RecordedRequest requestLine) {
                try {
                    JSONObject request = new JSONObject(requestLine.getBody().readUtf8());
                    String method = request.optString("method");
                    seen.add(method + "|" + requestLine.getHeader("Authorization")
                            + "|" + requestLine.getHeader("Mcp-Session-Id"));
                    if (method.startsWith("notifications/")) {
                        return new MockResponse().setResponseCode(202);
                    }
                    JSONObject result = new JSONObject();
                    boolean sse = false;
                    boolean initialize = false;
                    if ("initialize".equals(method)) {
                        result.put("protocolVersion", "2025-06-18");
                        result.put("capabilities", new JSONObject());
                        initialize = true;
                    } else if ("tools/list".equals(method)) {
                        result.put("tools", toolsList());
                        sse = true;
                    } else if ("tools/call".equals(method)) {
                        result = callResult(request.getJSONObject("params"));
                    }
                    JSONObject response = new JSONObject();
                    response.put("jsonrpc", "2.0");
                    response.put("id", wrongResponseId ? request.getInt("id") + 100 : request.get("id"));
                    response.put("result", result);
                    String payload = sse ? "event: message\ndata: " + response.toString() + "\n\n" : response.toString();
                    MockResponse mock = new MockResponse().setResponseCode(200)
                            .setHeader("Content-Type", sse ? "text/event-stream" : "application/json")
                            .setBody(payload);
                    if (initialize) mock.setHeader("Mcp-Session-Id", "sess-1");
                    return mock;
                } catch (Exception error) {
                    return new MockResponse().setResponseCode(500);
                }
            }
        });
        server.start();
        url = server.url("/mcp").newBuilder().host("127.0.0.1").build().toString();
    }

    @After
    public void stopServer() throws Exception {
        if (server != null) server.shutdown();
    }

    @Test
    public void connectRegistersToolsWithPrefixAndConfirmationFlags() throws Exception {
        List<Tool> tools = newClient().connect(NEVER);

        assertEquals(2, tools.size());
        Tool read = find(tools, "mcp_test_read_thing");
        Tool write = find(tools, "mcp_test_write_thing");
        assertTrue("readOnlyHint is advisory; MCP tools always require confirmation", read.requiresConfirmation());
        assertTrue("MCP tools always require confirmation", write.requiresConfirmation());
        assertTrue(read.description().startsWith("[MCP:test]"));

        assertTrue(seen.contains("initialize|Bearer tok|null"));
        assertTrue(seen.contains("notifications/initialized|Bearer tok|sess-1"));
        assertTrue(seen.contains("tools/list|Bearer tok|sess-1"));
    }

    @Test
    public void executeReturnsTextAndMarksServerErrors() throws Exception {
        List<Tool> tools = newClient().connect(NEVER);

        JSONObject args = new JSONObject();
        args.put("q", "world");
        assertEquals("hello world", find(tools, "mcp_test_read_thing").execute(args, NEVER));

        String error = find(tools, "mcp_test_write_thing").execute(new JSONObject(), NEVER);
        assertTrue(error.startsWith("ОШИБКА инструмента MCP"));
        assertTrue(error.contains("boom"));
    }

    @Test
    public void mismatchedJsonRpcResponseIdIsRejected() throws Exception {
        wrongResponseId = true;
        try {
            newClient().connect(NEVER);
            fail("expected IOException for mismatched JSON-RPC id");
        } catch (IOException expected) {
            assertTrue(expected.getMessage().contains("пустой ответ"));
        }
    }

    @Test
    public void remoteHttpEndpointIsRejected() throws Exception {
        try {
            new McpClient("x", "http://example.com/mcp", null).connect(NEVER);
            fail("expected IOException for non-local http");
        } catch (IOException expected) {
            // ok
        }
    }

    @Test
    public void serverNameIsSanitizedIntoToolPrefix() {
        assertEquals("mcp_my_server_com_", new McpClient("my server.com", url, null).toolPrefix());
    }

    // ---------- вспомогательное ----------

    private McpClient newClient() {
        Map<String, String> headers = new HashMap<String, String>();
        headers.put("Authorization", "Bearer tok");
        return new McpClient("test", url, headers);
    }

    private static Tool find(List<Tool> tools, String name) {
        for (Tool tool : tools) if (name.equals(tool.name())) return tool;
        assertNotNull("tool not found: " + name, null);
        return null;
    }

    private static JSONArray toolsList() throws Exception {
        JSONObject schema = new JSONObject();
        schema.put("type", "object");
        schema.put("properties", new JSONObject());

        JSONObject read = new JSONObject();
        read.put("name", "read_thing");
        read.put("description", "reads");
        read.put("inputSchema", schema);
        JSONObject annotations = new JSONObject();
        annotations.put("readOnlyHint", true);
        read.put("annotations", annotations);

        JSONObject write = new JSONObject();
        write.put("name", "write_thing");
        write.put("description", "writes");
        write.put("inputSchema", schema);

        JSONArray tools = new JSONArray();
        tools.put(read);
        tools.put(write);
        return tools;
    }

    private static JSONObject callResult(JSONObject params) throws Exception {
        String name = params.getString("name");
        JSONObject part = new JSONObject();
        part.put("type", "text");
        JSONObject result = new JSONObject();
        if ("write_thing".equals(name)) {
            part.put("text", "boom");
            result.put("isError", true);
        } else {
            JSONObject arguments = params.optJSONObject("arguments");
            part.put("text", "hello " + (arguments == null ? "" : arguments.optString("q", "")));
        }
        JSONArray content = new JSONArray();
        content.put(part);
        result.put("content", content);
        return result;
    }

}