package com.aicouncil.app;

import okhttp3.MediaType;
import okhttp3.OkHttpClient;
import okhttp3.Request;
import okhttp3.RequestBody;
import okhttp3.ResponseBody;
import org.json.JSONArray;
import org.json.JSONObject;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.TimeUnit;

/**
 * Минимальный клиент MCP (Streamable HTTP, JSON-RPC 2.0): initialize, tools/list, tools/call.
 * Каждый инструмент сервера превращается в {@link Tool} с именем mcp_<сервер>_<инструмент>.
 * Инструменты, не помеченные readOnlyHint=true, требуют подтверждения пользователя.
 * Токены передаются только в заголовках, которые задаёт вызывающий код; наружу не логируются.
 */
public final class McpClient {
    private static final MediaType JSON = MediaType.parse("application/json; charset=utf-8");
    private static final int MAX_RESPONSE_BYTES = 1_000_000;

    private final String serverName;
    private final String url;
    private final Map<String, String> headers;
    private final OkHttpClient http;
    private String sessionId = "";
    private int nextId = 1;
    private final Set<okhttp3.Call> activeCalls = ConcurrentHashMap.newKeySet();

    public McpClient(String serverName, String url, Map<String, String> headers) {
        this.serverName = sanitize(serverName == null || serverName.isEmpty() ? "server" : serverName);
        this.url = url == null ? "" : url.trim();
        this.headers = headers == null ? Collections.<String, String>emptyMap() : new HashMap<String, String>(headers);
        this.http = new OkHttpClient.Builder()
                .connectTimeout(20, TimeUnit.SECONDS)
                .readTimeout(60, TimeUnit.SECONDS)
                .callTimeout(90, TimeUnit.SECONDS)
                .retryOnConnectionFailure(false)
                .build();
    }

    public String toolPrefix() { return "mcp_" + serverName + "_"; }

    /** Interrupts in-flight MCP requests, for example when the user presses Stop. */
    public void cancelAll() {
        for (okhttp3.Call call : activeCalls) {
            try { call.cancel(); } catch (Exception ignored) { }
        }
    }

    /** Подключается к серверу и возвращает его инструменты. */
    public synchronized List<Tool> connect(ChatCompletionsClient.Cancellation cancellation) throws Exception {
        if (url.isEmpty() || !EndpointPolicy.isAllowedApiBase(url)) {
            throw new IOException("MCP: разрешены только HTTPS-адреса (HTTP — только локальные).");
        }
        JSONObject params = new JSONObject();
        params.put("protocolVersion", "2025-06-18");
        params.put("capabilities", new JSONObject());
        params.put("clientInfo", new JSONObject().put("name", "AI-Council-Android").put("version", "agent-mode"));
        rpc("initialize", params, cancellation);
        notifyServer("notifications/initialized", cancellation);

        JSONObject listed = rpc("tools/list", new JSONObject(), cancellation);
        JSONArray array = listed.optJSONArray("tools");
        List<Tool> tools = new ArrayList<Tool>();
        if (array != null) {
            for (int i = 0; i < array.length(); i++) {
                JSONObject item = array.optJSONObject(i);
                if (item == null || item.optString("name", "").isEmpty()) continue;
                tools.add(new McpTool(item));
            }
        }
        return tools;
    }

    private final class McpTool implements Tool {
        private final String remoteName, localName, description;
        private final JSONObject schema;

        McpTool(JSONObject item) throws Exception {
            remoteName = item.optString("name");
            String name = (toolPrefix() + sanitize(remoteName));
            localName = name.length() > 64 ? name.substring(0, 64) : name;
            description = item.optString("description", remoteName);
            JSONObject s = item.optJSONObject("inputSchema");
            schema = s != null ? s : new JSONObject("{\"type\":\"object\",\"properties\":{}}");
            // MCP annotations are hints supplied by the remote server, not a security boundary.
            // Even a tool marked readOnlyHint=true requires explicit user approval.
        }

        @Override public String name() { return localName; }
        @Override public String description() { return "[MCP:" + serverName + "] " + description; }
        @Override public JSONObject inputSchema() { return schema; }
        @Override public boolean requiresConfirmation() { return true; }

        @Override
        public String execute(JSONObject arguments, ChatCompletionsClient.Cancellation cancellation) throws Exception {
            JSONObject params = new JSONObject();
            params.put("name", remoteName);
            params.put("arguments", arguments == null ? new JSONObject() : arguments);
            JSONObject result = rpc("tools/call", params, cancellation);
            StringBuilder text = new StringBuilder();
            JSONArray content = result.optJSONArray("content");
            if (content != null) {
                for (int i = 0; i < content.length(); i++) {
                    JSONObject part = content.optJSONObject(i);
                    if (part != null && "text".equals(part.optString("type"))) {
                        if (text.length() > 0) text.append('\n');
                        text.append(part.optString("text", ""));
                    }
                }
            }
            String out = text.length() == 0 ? result.toString() : text.toString();
            return result.optBoolean("isError", false) ? "ОШИБКА инструмента MCP: " + out : out;
        }
    }

    private synchronized JSONObject rpc(String method, JSONObject params, ChatCompletionsClient.Cancellation cancellation) throws Exception {
        final int id = nextId++;
        JSONObject body = new JSONObject();
        body.put("jsonrpc", "2.0");
        body.put("id", id);
        body.put("method", method);
        body.put("params", params);
        String raw = post(body, cancellation);
        JSONObject response = findResponse(raw, id);
        if (response == null) throw new IOException("MCP: пустой ответ на " + method);
        JSONObject error = response.optJSONObject("error");
        if (error != null) throw new IOException("MCP: " + error.optString("message", "ошибка сервера"));
        JSONObject result = response.optJSONObject("result");
        return result == null ? new JSONObject() : result;
    }

    private void notifyServer(String method, ChatCompletionsClient.Cancellation cancellation) throws Exception {
        JSONObject body = new JSONObject();
        body.put("jsonrpc", "2.0");
        body.put("method", method);
        post(body, cancellation);
    }

    private String post(JSONObject body, ChatCompletionsClient.Cancellation cancellation) throws Exception {
        if (cancellation != null && cancellation.isCancelled()) throw new IOException("Отменено");
        Request.Builder builder = new Request.Builder().url(url)
                .header("Accept", "application/json, text/event-stream")
                .post(RequestBody.create(body.toString(), JSON));
        for (Map.Entry<String, String> header : headers.entrySet()) builder.header(header.getKey(), header.getValue());
        if (!sessionId.isEmpty()) builder.header("Mcp-Session-Id", sessionId);
        okhttp3.Call call = http.newCall(builder.build());
        activeCalls.add(call);
        try {
            if (cancellation != null && cancellation.isCancelled()) call.cancel();
            try (okhttp3.Response response = call.execute()) {
                if (cancellation != null && cancellation.isCancelled()) throw new IOException("Отменено");
                String session = response.header("Mcp-Session-Id");
                if (session != null && !session.isEmpty()) sessionId = session;
                String raw = readLimited(response.body());
                if (!response.isSuccessful()) {
                    throw new IOException("MCP HTTP " + response.code() + (response.code() == 401 || response.code() == 403
                            ? " — проверьте токен доступа" : ""));
                }
                return raw;
            }
        } finally {
            activeCalls.remove(call);
        }
    }

    /** Ответ может быть обычным JSON или потоком SSE (строки data: ...). */
    private static JSONObject findResponse(String raw, int id) {
        if (raw == null || raw.trim().isEmpty()) return null;
        String trimmed = raw.trim();
        try {
            if (trimmed.startsWith("{")) {
                JSONObject candidate = new JSONObject(trimmed);
                return candidate.optInt("id", -1) == id ? candidate : null;
            }
        } catch (Exception ignored) { }
        for (String line : trimmed.split("\\r?\\n")) {
            if (!line.startsWith("data:")) continue;
            try {
                JSONObject candidate = new JSONObject(line.substring(5).trim());
                if (candidate.optInt("id", -1) == id) return candidate;
            } catch (Exception ignored) { }
        }
        return null;
    }

    private static String readLimited(ResponseBody body) throws IOException {
        if (body == null) return "";
        try (InputStream input = body.byteStream(); ByteArrayOutputStream bytes = new ByteArrayOutputStream()) {
            byte[] buffer = new byte[4096];
            int total = 0, count;
            while (total < MAX_RESPONSE_BYTES && (count = input.read(buffer, 0, Math.min(buffer.length, MAX_RESPONSE_BYTES - total))) != -1) {
                bytes.write(buffer, 0, count);
                total += count;
            }
            if (total == MAX_RESPONSE_BYTES && input.read() != -1) {
                throw new IOException("MCP response exceeds " + MAX_RESPONSE_BYTES + " bytes");
            }
            return new String(bytes.toByteArray(), StandardCharsets.UTF_8);
        }
    }

    private static String sanitize(String value) {
        return value.replaceAll("[^a-zA-Z0-9_-]", "_");
    }
}
