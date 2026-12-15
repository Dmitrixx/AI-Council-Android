package com.aicouncil.app;

import okhttp3.Call;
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
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.TimeUnit;

/**
 * Непотоковый OpenAI-совместимый клиент с поддержкой tools / tool_calls.
 * Существующий ChatCompletionsClient не меняется: он по-прежнему обслуживает совет.
 */
public final class AgentChatClient {
    public static final class Reply {
        /** Сообщение ассистента целиком (content и tool_calls) либо null при ошибке. */
        public final JSONObject message;
        public final String finishReason;
        public final String error;
        public final boolean cancelled;
        public final int completionTokens;
        public final boolean usageReported;
        /** True when a provider may have processed and charged the request. */
        public final boolean requestMayHaveBeenProcessed;

        Reply(JSONObject message, String finishReason, String error, boolean cancelled) {
            this(message, finishReason, error, cancelled, 0, false, false);
        }

        Reply(JSONObject message, String finishReason, String error, boolean cancelled,
              int completionTokens, boolean usageReported, boolean requestMayHaveBeenProcessed) {
            this.message = message;
            this.finishReason = finishReason == null ? "" : finishReason;
            this.error = error == null ? "" : error;
            this.cancelled = cancelled;
            this.completionTokens = Math.max(0, completionTokens);
            this.usageReported = usageReported;
            this.requestMayHaveBeenProcessed = requestMayHaveBeenProcessed;
        }
    }

    private static final MediaType JSON = MediaType.parse("application/json; charset=utf-8");
    private static final int MAX_RESPONSE_BYTES = 2_000_000;
    private final OkHttpClient http;
    private final Set<Call> activeCalls = ConcurrentHashMap.newKeySet();

    public AgentChatClient() {
        http = new OkHttpClient.Builder()
                .connectTimeout(20, TimeUnit.SECONDS)
                .readTimeout(120, TimeUnit.SECONDS)
                .writeTimeout(30, TimeUnit.SECONDS)
                .callTimeout(150, TimeUnit.SECONDS)
                .retryOnConnectionFailure(false)
                .build();
    }

    public Reply chat(String endpoint, JSONObject body, String model, String apiKey,
                      boolean sendAuthorization, ChatCompletionsClient.Cancellation cancellation) {
        String target = normalizeChatEndpoint(endpoint);
        if (target.isEmpty() || !EndpointPolicy.isAllowedApiBase(endpoint)) {
            return new Reply(null, "", "Ошибка настроек: облачные API должны использовать HTTPS; HTTP разрешён только локальным адресам.", false);
        }
        try {
            body.put("stream", false);
        } catch (Exception e) {
            return new Reply(null, "", "Ошибка запроса: не удалось подготовить JSON.", false);
        }
        int retry = 0;
        while (true) {
            if (isCancelled(cancellation)) return new Reply(null, "", "", true);
            Request.Builder builder = new Request.Builder().url(target)
                    .header("Accept", "application/json")
                    .post(RequestBody.create(body.toString(), JSON));
            if (sendAuthorization && apiKey != null && !apiKey.trim().isEmpty()) {
                builder.header("Authorization", "Bearer " + apiKey.trim());
            }
            Call call = http.newCall(builder.build());
            activeCalls.add(call);
            try (okhttp3.Response response = call.execute()) {
                String raw = readLimited(response.body(), MAX_RESPONSE_BYTES);
                if (!response.isSuccessful()) {
                    int code = response.code();
                    if (code == 400 && canFallbackMaxCompletionTokens(raw, body)) {
                        try {
                            int maxTokens = body.optInt("max_tokens", 0);
                            body.remove("max_tokens");
                            body.put("max_completion_tokens", maxTokens);
                            continue;
                        } catch (Exception invalidFallback) {
                            return new Reply(null, "", "Ошибка запроса: не удалось подготовить совместимый лимит токенов.", false);
                        }
                    }
                    // A 429 is a refusal before generation; a 5xx may have happened after generation.
                    if (code == 429 && retry < 2) {
                        retry++;
                        if (!sleepBeforeRetry(retry, cancellation)) return new Reply(null, "", "", true);
                        continue;
                    }
                    boolean mayHaveBeenProcessed = code >= 500 && code <= 599;
                    return new Reply(null, "", ProviderErrorFormatter.formatHttpError(code, raw, model, apiKey),
                            false, 0, false, mayHaveBeenProcessed);
                }
                JSONObject json = new JSONObject(raw);
                int completionTokens = reportedCompletionTokens(json);
                boolean usageReported = completionTokens >= 0;
                if (isCancelled(cancellation)) {
                    return new Reply(null, "", "", true, Math.max(0, completionTokens), usageReported, true);
                }
                JSONArray choices = json.optJSONArray("choices");
                JSONObject choice = choices == null ? null : choices.optJSONObject(0);
                JSONObject message = choice == null ? null : choice.optJSONObject("message");
                if (message == null) {
                    return new Reply(null, "", "Ошибка API: в ответе нет сообщения ассистента.",
                            false, Math.max(0, completionTokens), usageReported, true);
                }
                return new Reply(message, choice.optString("finish_reason", ""), "", false,
                        Math.max(0, completionTokens), usageReported, true);
            } catch (IOException io) {
                // The request was sent to OkHttp; conservatively hold its reservation.
                if (isCancelled(cancellation) || call.isCanceled()) {
                    return new Reply(null, "", "", true, 0, false, true);
                }
                return new Reply(null, "", "Ошибка запроса: " + io.getClass().getSimpleName()
                        + (io.getMessage() == null ? "" : " — " + SecretRedactor.redact(io.getMessage(), apiKey))
                        + "\nПроверьте подключение и доступность модели.", false, 0, false, true);
            } catch (Exception parse) {
                return new Reply(null, "", "Ошибка API: не удалось разобрать ответ провайдера.",
                        false, 0, false, true);
            } finally {
                activeCalls.remove(call);
            }
        }
    }

    private static boolean canFallbackMaxCompletionTokens(String raw, JSONObject body) {
        if (body == null || !body.has("max_tokens") || raw == null) return false;
        String message = raw.toLowerCase(java.util.Locale.ROOT);
        return message.contains("max_tokens")
                && (message.contains("not supported") || message.contains("unsupported")
                || message.contains("unrecognized") || message.contains("unknown parameter")
                || message.contains("use max_completion_tokens") || message.contains("max_completion_tokens"));
    }

    private static int reportedCompletionTokens(JSONObject response) {
        JSONObject usage = response == null ? null : response.optJSONObject("usage");
        if (usage == null) return -1;
        Object raw = usage.opt("completion_tokens");
        if (!(raw instanceof Number)) raw = usage.opt("output_tokens");
        if (raw instanceof Number) {
            long value = ((Number) raw).longValue();
            return value < 0L || value > Integer.MAX_VALUE ? -1 : (int) value;
        }
        if (raw instanceof String) {
            try {
                long value = Long.parseLong(((String) raw).trim());
                return value < 0L || value > Integer.MAX_VALUE ? -1 : (int) value;
            } catch (NumberFormatException ignored) { return -1; }
        }
        return -1;
    }

    public void cancelAll() {
        for (Call call : activeCalls) {
            try { call.cancel(); } catch (Exception ignored) { }
        }
    }

    private static boolean sleepBeforeRetry(int retry, ChatCompletionsClient.Cancellation cancellation) {
        try {
            Thread.sleep(retry == 1 ? 450L : 1000L);
            return !isCancelled(cancellation);
        } catch (InterruptedException interrupted) {
            Thread.currentThread().interrupt();
            return false;
        }
    }

    private static boolean isCancelled(ChatCompletionsClient.Cancellation cancellation) {
        return Thread.currentThread().isInterrupted() || cancellation != null && cancellation.isCancelled();
    }

    private static String normalizeChatEndpoint(String endpoint) {
        if (endpoint == null || endpoint.trim().isEmpty()) return "";
        String target = endpoint.trim();
        while (target.endsWith("/")) target = target.substring(0, target.length() - 1);
        try {
            java.net.URL parsed = new java.net.URL(target);
            if (!parsed.getPath().endsWith("/chat/completions")) target += "/chat/completions";
            return target;
        } catch (Exception ignored) { return ""; }
    }

    private static String readLimited(ResponseBody body, int maximumBytes) throws IOException {
        if (body == null) return "";
        try (InputStream input = body.byteStream(); ByteArrayOutputStream bytes = new ByteArrayOutputStream()) {
            byte[] buffer = new byte[4096];
            int total = 0;
            int count;
            while (total < maximumBytes && (count = input.read(buffer, 0, Math.min(buffer.length, maximumBytes - total))) != -1) {
                bytes.write(buffer, 0, count);
                total += count;
            }
            return new String(bytes.toByteArray(), StandardCharsets.UTF_8);
        }
    }
}
