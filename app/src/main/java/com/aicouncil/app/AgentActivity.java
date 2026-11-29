package com.aicouncil.app;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.SharedPreferences;
import android.graphics.Color;
import android.os.Bundle;
import android.text.InputType;
import android.view.View;
import android.view.ViewGroup;
import android.widget.Button;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;
import android.widget.Toast;

import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;

/**
 * Отдельный экран «Агент»: задача -> цикл инструментов -> ответ, лента шагов, подтверждение
 * опасных действий и подключение MCP-сервера. Не трогает MainActivity.
 *
 * Ключ API и токен MCP держатся только в памяти экрана и не сохраняются. Сохраняются
 * только адрес API, модель и адрес MCP. Интеграция с зашифрованными слотами MainActivity — следующий шаг.
 */
public class AgentActivity extends Activity {
    private static final int BG = 0xFF14181C, SURFACE = 0xFF1E2327, TEXT = 0xFFEAF0F2, MUTED = 0xFF9AA7AD, ACCENT = 0xFF4FD1A5;
    private static final String PREFS = "agent_prefs";

    private final ExecutorService pool = Executors.newCachedThreadPool();
    private final ToolRegistry registry = new ToolRegistry();
    private AgentLoopEngine engine;
    private volatile boolean cancelled;

    private EditText endpointEt, modelEt, keyEt, mcpUrlEt, mcpTokenEt, taskEt;
    private TextView statusTv, logTv, answerTv;
    private Button runBtn, stopBtn, mcpBtn;
    private ScrollView scroll;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        registry.register(BuiltinTools.calculator());
        engine = new AgentLoopEngine(new AgentChatClient(), registry);
        buildUi();
        SharedPreferences prefs = getSharedPreferences(PREFS, MODE_PRIVATE);
        endpointEt.setText(prefs.getString("endpoint", "https://api.openai.com/v1"));
        modelEt.setText(prefs.getString("model", ""));
        mcpUrlEt.setText(prefs.getString("mcp_url", ""));
        updateStatus();
    }

    private void buildUi() {
        scroll = new ScrollView(this);
        scroll.setBackgroundColor(BG);
        final LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        final int pad = dp(16);
        root.setPadding(pad, pad, pad, pad);
        scroll.addView(root, new ViewGroup.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        scroll.setOnApplyWindowInsetsListener(new View.OnApplyWindowInsetsListener() {
            @Override public android.view.WindowInsets onApplyWindowInsets(View v, android.view.WindowInsets insets) {
                root.setPadding(pad, pad + insets.getSystemWindowInsetTop(), pad, pad + insets.getSystemWindowInsetBottom());
                return insets;
            }
        });

        root.addView(label("AI Council · Агент", 22, TEXT));
        statusTv = label("", 13, MUTED);
        root.addView(statusTv);

        root.addView(label("Модель (OpenAI-совместимый API, нужен tool calling)", 13, MUTED));
        endpointEt = field("https://api.openai.com/v1", false, false);
        modelEt = field("Имя модели", false, false);
        keyEt = field("API-ключ (только в памяти, не сохраняется)", true, false);
        root.addView(endpointEt);
        root.addView(modelEt);
        root.addView(keyEt);

        root.addView(label("MCP-коннектор (необязательно)", 13, MUTED));
        mcpUrlEt = field("https://…/mcp", false, false);
        mcpTokenEt = field("Токен доступа (не сохраняется)", true, false);
        mcpBtn = button("Подключить MCP", new View.OnClickListener() {
            @Override public void onClick(View v) { connectMcp(); }
        });
        root.addView(mcpUrlEt);
        root.addView(mcpTokenEt);
        root.addView(mcpBtn);

        root.addView(label("Задача", 13, MUTED));
        taskEt = field("Что нужно сделать?", false, true);
        root.addView(taskEt);

        LinearLayout row = new LinearLayout(this);
        row.setOrientation(LinearLayout.HORIZONTAL);
        runBtn = button("Запустить", new View.OnClickListener() {
            @Override public void onClick(View v) { runAgent(); }
        });
        stopBtn = button("Стоп", new View.OnClickListener() {
            @Override public void onClick(View v) { stopAgent(); }
        });
        stopBtn.setEnabled(false);
        row.addView(runBtn, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        row.addView(stopBtn, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        root.addView(row);

        root.addView(label("Шаги", 13, MUTED));
        logTv = label("", 12, MUTED);
        logTv.setTextIsSelectable(true);
        root.addView(logTv);
        root.addView(label("Ответ", 13, MUTED));
        answerTv = label("", 15, TEXT);
        answerTv.setTextIsSelectable(true);
        root.addView(answerTv);

        setContentView(scroll);
    }

    // ---------- запуск агента ----------

    private void runAgent() {
        final String task = taskEt.getText().toString().trim();
        final String endpoint = endpointEt.getText().toString().trim();
        final String model = modelEt.getText().toString().trim();
        final String key = keyEt.getText().toString().trim();
        if (task.isEmpty() || endpoint.isEmpty() || model.isEmpty()) {
            Toast.makeText(this, "Заполните адрес API, модель и задачу", Toast.LENGTH_SHORT).show();
            return;
        }
        getSharedPreferences(PREFS, MODE_PRIVATE).edit()
                .putString("endpoint", endpoint).putString("model", model)
                .putString("mcp_url", mcpUrlEt.getText().toString().trim()).apply();

        final AgentLoopEngine.Config cfg = new AgentLoopEngine.Config();
        cfg.endpoint = endpoint;
        cfg.model = model;
        cfg.apiKey = key;
        cfg.sendAuthorization = !key.isEmpty();

        cancelled = false;
        logTv.setText("");
        answerTv.setText("");
        setRunning(true);
        pool.execute(new Runnable() {
            @Override public void run() {
                final AgentLoopEngine.Result result = engine.run(cfg, task, new ChatCompletionsClient.Cancellation() {
                    @Override public boolean isCancelled() { return cancelled; }
                }, new AgentLoopEngine.Listener() {
                    @Override public void onStep(int step, int maxSteps) { log("Шаг " + step + "/" + maxSteps); }
                    @Override public void onToolCall(String toolName, String argumentsJson) {
                        log("→ " + toolName + " " + truncate(argumentsJson, 200));
                    }
                    @Override public void onToolResult(String toolName, String result, boolean error) {
                        log((error ? "✗ " : "✓ ") + toolName + ": " + truncate(result.replace('\n', ' '), 300));
                    }
                }, new AgentLoopEngine.ConfirmationHandler() {
                    @Override public boolean confirm(String toolName, String argumentsJson) {
                        return askConfirmation(toolName, argumentsJson);
                    }
                });
                runOnUiThread(new Runnable() {
                    @Override public void run() {
                        if (result.cancelled) answerTv.setText("Остановлено.");
                        else if (!result.error.isEmpty()) answerTv.setText(result.error);
                        else answerTv.setText((result.stoppedByStepLimit ? "[достигнут лимит шагов]\n\n" : "") + result.text);
                        setRunning(false);
                    }
                });
            }
        });
    }

    private void stopAgent() {
        cancelled = true;
        engine.cancelAll();
    }

    /** Вызывается из фонового потока; блокирует до ответа пользователя (таймаут 2 минуты = отказ). */
    private boolean askConfirmation(final String toolName, final String argumentsJson) {
        final CountDownLatch latch = new CountDownLatch(1);
        final AtomicBoolean allowed = new AtomicBoolean(false);
        runOnUiThread(new Runnable() {
            @Override public void run() {
                if (isFinishing()) { latch.countDown(); return; }
                new AlertDialog.Builder(AgentActivity.this)
                        .setTitle("Разрешить действие?")
                        .setMessage(toolName + "\n\n" + truncate(argumentsJson, 600))
                        .setPositiveButton("Разрешить", new android.content.DialogInterface.OnClickListener() {
                            @Override public void onClick(android.content.DialogInterface d, int which) { allowed.set(true); latch.countDown(); }
                        })
                        .setNegativeButton("Отклонить", new android.content.DialogInterface.OnClickListener() {
                            @Override public void onClick(android.content.DialogInterface d, int which) { latch.countDown(); }
                        })
                        .setOnCancelListener(new android.content.DialogInterface.OnCancelListener() {
                            @Override public void onCancel(android.content.DialogInterface d) { latch.countDown(); }
                        })
                        .show();
            }
        });
        try {
            latch.await(120, TimeUnit.SECONDS);
        } catch (InterruptedException interrupted) {
            Thread.currentThread().interrupt();
            return false;
        }
        return allowed.get();
    }

    // ---------- MCP ----------

    private void connectMcp() {
        final String url = mcpUrlEt.getText().toString().trim();
        final String token = mcpTokenEt.getText().toString().trim();
        if (url.isEmpty()) {
            Toast.makeText(this, "Укажите адрес MCP-сервера", Toast.LENGTH_SHORT).show();
            return;
        }
        mcpBtn.setEnabled(false);
        pool.execute(new Runnable() {
            @Override public void run() {
                String message;
                try {
                    String host;
                    try { host = new java.net.URL(url).getHost(); } catch (Exception badUrl) { host = "mcp"; }
                    Map<String, String> headers = new HashMap<String, String>();
                    if (!token.isEmpty()) headers.put("Authorization", "Bearer " + token);
                    McpClient client = new McpClient(host, url, headers);
                    registry.unregisterPrefix(client.toolPrefix());
                    List<Tool> tools = client.connect(new ChatCompletionsClient.Cancellation() {
                        @Override public boolean isCancelled() { return false; }
                    });
                    for (Tool tool : tools) registry.register(tool);
                    message = "MCP подключён: инструментов — " + tools.size();
                } catch (Exception e) {
                    message = "MCP ошибка: " + (e.getMessage() == null ? e.getClass().getSimpleName() : e.getMessage());
                }
                final String shown = message;
                runOnUiThread(new Runnable() {
                    @Override public void run() {
                        mcpBtn.setEnabled(true);
                        Toast.makeText(AgentActivity.this, shown, Toast.LENGTH_LONG).show();
                        updateStatus();
                    }
                });
            }
        });
    }

    // ---------- UI-помощники ----------

    private void updateStatus() {
        statusTv.setText("Доступно инструментов: " + registry.size()
                + " · действия, меняющие данные, требуют подтверждения");
    }

    private void setRunning(boolean running) {
        runBtn.setEnabled(!running);
        stopBtn.setEnabled(running);
    }

    private void log(final String line) {
        runOnUiThread(new Runnable() {
            @Override public void run() {
                String current = logTv.getText().toString();
                if (current.length() > 20000) current = current.substring(current.length() - 15000);
                logTv.setText(current + line + "\n");
            }
        });
    }

    private static String truncate(String value, int limit) {
        if (value == null) return "";
        return value.length() > limit ? value.substring(0, limit) + "…" : value;
    }

    private TextView label(String text, int sp, int color) {
        TextView tv = new TextView(this);
        tv.setText(text);
        tv.setTextSize(sp);
        tv.setTextColor(color);
        tv.setPadding(0, dp(8), 0, dp(4));
        return tv;
    }

    private EditText field(String hint, boolean secret, boolean multiline) {
        EditText et = new EditText(this);
        et.setHint(hint);
        et.setHintTextColor(MUTED);
        et.setTextColor(TEXT);
        et.setBackgroundColor(SURFACE);
        et.setPadding(dp(12), dp(10), dp(12), dp(10));
        et.setSingleLine(!multiline);
        int type = InputType.TYPE_CLASS_TEXT;
        if (secret) type |= InputType.TYPE_TEXT_VARIATION_PASSWORD;
        if (multiline) { type |= InputType.TYPE_TEXT_FLAG_MULTI_LINE; et.setMinLines(3); }
        et.setInputType(type);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        lp.bottomMargin = dp(8);
        et.setLayoutParams(lp);
        return et;
    }

    private Button button(String text, View.OnClickListener listener) {
        Button b = new Button(this);
        b.setText(text);
        b.setTextColor(Color.BLACK);
        b.setBackgroundColor(ACCENT);
        b.setOnClickListener(listener);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        lp.setMargins(0, dp(4), dp(8), dp(4));
        b.setLayoutParams(lp);
        return b;
    }

    private int dp(int value) {
        return Math.round(value * getResources().getDisplayMetrics().density);
    }

    @Override
    protected void onDestroy() {
        cancelled = true;
        if (engine != null) engine.cancelAll();
        pool.shutdownNow();
        super.onDestroy();
    }
}
