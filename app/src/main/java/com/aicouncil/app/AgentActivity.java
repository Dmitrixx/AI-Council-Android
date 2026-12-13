package com.aicouncil.app;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.ClipData;
import android.content.ClipboardManager;
import android.content.DialogInterface;
import android.content.SharedPreferences;
import android.graphics.Color;
import android.graphics.drawable.GradientDrawable;
import android.os.Bundle;
import android.text.InputType;
import android.view.View;
import android.view.ViewGroup;
import android.view.WindowInsets;
import android.widget.Button;
import android.widget.CheckBox;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;
import android.widget.Toast;

import java.util.ArrayList;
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
 * опасных действий, веб-поиск, чтение страниц, MCP-сервер и продолжение диалога
 * (последние реплики хранятся только в памяти экрана). Не трогает MainActivity.
 *
 * Секреты (ключи API, токен MCP) по умолчанию держатся только в памяти. Если включена
 * опция «Запомнить», они шифруются Android Keystore (CouncilCrypto); если шифрование
 * не сработало, секрет не сохраняется вообще (в отличие от CouncilCrypto.encrypt, который
 * при ошибке возвращает исходный текст).
 */
public class AgentActivity extends Activity {
    private static final int BG = 0xFF070D0A, SURFACE = 0xFF0E1813, FIELD = 0xFF09110D, STROKE = 0xFF1D3429, TEXT = 0xFFECF5F0, MUTED = 0xFF86A396, ACCENT = 0xFF2EE58B;
    private static final String PREFS = "agent_prefs";
    private static final String ENC = "enc:";
    /** Сколько реплик (user + assistant) помнит диалог — 6 пар. */
    private static final int MAX_HISTORY_ENTRIES = 12;
    private static final int MAX_HISTORY_CHARS = 4000;

    private final ExecutorService pool = Executors.newCachedThreadPool();
    private final ToolRegistry registry = new ToolRegistry();
    private final ArrayList<String[]> history = new ArrayList<String[]>();
    private WebPageFetchClient fetcher;
    private WebSearchService webSearch;
    private AgentLoopEngine engine;
    private volatile McpClient activeMcpClient;
    private volatile boolean cancelled;

    private EditText endpointEt, modelEt, keyEt, braveEt, tavilyEt, mcpUrlEt, mcpTokenEt, maxStepsEt, taskEt;
    private CheckBox rememberCb;
    private TextView statusTv, logTv, answerTv;
    private Button runBtn, stopBtn, mcpBtn, copyBtn, newChatBtn;
    private ScrollView scroll;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        fetcher = new WebPageFetchClient();
        webSearch = new WebSearchService(pool, new WebSearchClient(), fetcher);
        registry.register(BuiltinTools.calculator());
        registry.register(UrlTools.readUrl(webSearch, fetcher));
        engine = new AgentLoopEngine(new AgentChatClient(), registry);
        buildUi();
        SharedPreferences prefs = getSharedPreferences(PREFS, MODE_PRIVATE);
        endpointEt.setText(prefs.getString("endpoint", "https://api.openai.com/v1"));
        modelEt.setText(prefs.getString("model", ""));
        mcpUrlEt.setText(prefs.getString("mcp_url", ""));
        maxStepsEt.setText(prefs.getString("max_steps", "8"));
        keyEt.setText(loadSecret(prefs, "s_api"));
        braveEt.setText(loadSecret(prefs, "s_brave"));
        tavilyEt.setText(loadSecret(prefs, "s_tavily"));
        mcpTokenEt.setText(loadSecret(prefs, "s_mcp"));
        rememberCb.setChecked(prefs.getBoolean("remember", false));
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
            @Override public WindowInsets onApplyWindowInsets(View v, WindowInsets insets) {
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
        keyEt = field("API-ключ (необязательно для локальных моделей)", true, false);
        root.addView(endpointEt);
        root.addView(modelEt);
        root.addView(keyEt);

        root.addView(label("Веб-поиск: Wikipedia и DuckDuckGo работают без ключей; ключи улучшают результаты", 13, MUTED));
        braveEt = field("Brave Search API-ключ (необязательно)", true, false);
        tavilyEt = field("Tavily API-ключ (необязательно)", true, false);
        root.addView(braveEt);
        root.addView(tavilyEt);

        root.addView(label("MCP-коннектор (необязательно)", 13, MUTED));
        mcpUrlEt = field("https://…/mcp", false, false);
        mcpTokenEt = field("Токен доступа MCP", true, false);
        mcpBtn = button("Подключить MCP", new View.OnClickListener() {
            @Override public void onClick(View v) { connectMcp(); }
        });
        root.addView(mcpUrlEt);
        root.addView(mcpTokenEt);
        root.addView(mcpBtn);

        root.addView(label("Максимум шагов агента (1–20)", 13, MUTED));
        maxStepsEt = field("8", false, false);
        maxStepsEt.setInputType(InputType.TYPE_CLASS_NUMBER);
        root.addView(maxStepsEt);

        rememberCb = new CheckBox(this);
        rememberCb.setText("Запомнить ключи на устройстве (шифруются Android Keystore)");
        rememberCb.setTextColor(MUTED);
        root.addView(rememberCb);

        root.addView(label("Задача (диалог продолжается, пока не нажмёте «Новый диалог»)", 13, MUTED));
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

        LinearLayout resultRow = new LinearLayout(this);
        resultRow.setOrientation(LinearLayout.HORIZONTAL);
        copyBtn = button("Копировать ответ", new View.OnClickListener() {
            @Override public void onClick(View v) { copyAnswer(); }
        });
        newChatBtn = button("Новый диалог", new View.OnClickListener() {
            @Override public void onClick(View v) { newDialog(); }
        });
        resultRow.addView(copyBtn, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        resultRow.addView(newChatBtn, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        root.addView(resultRow);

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
        savePreferences();

        // Ключи поиска могли измениться между запусками: перерегистрируем инструмент.
        registry.register(BuiltinTools.webSearch(webSearch,
                braveEt.getText().toString().trim(), tavilyEt.getText().toString().trim()));
        updateStatus();

        final AgentLoopEngine.Config cfg = new AgentLoopEngine.Config();
        cfg.endpoint = endpoint;
        cfg.model = model;
        cfg.apiKey = key;
        cfg.sendAuthorization = !key.isEmpty();
        cfg.maxSteps = parseMaxSteps();
        cfg.history = new ArrayList<String[]>(history);

        cancelled = false;
        logTv.setText("");
        answerTv.setText("");
        setRunning(true);
        pool.execute(new Runnable() {
            @Override public void run() {
                final AgentLoopEngine.Result finished = engine.run(cfg, task, new ChatCompletionsClient.Cancellation() {
                    @Override public boolean isCancelled() { return cancelled; }
                }, new AgentLoopEngine.Listener() {
                    @Override public void onStep(int step, int maxSteps) { log("Шаг " + step + "/" + maxSteps); }
                    @Override public void onToolCall(String toolName, String argumentsJson) {
                        log("→ " + toolName + " " + truncate(argumentsJson, 200));
                    }
                    @Override public void onToolResult(String toolName, String output, boolean error) {
                        log((error ? "✗ " : "✓ ") + toolName + ": " + truncate(output.replace('\n', ' '), 300));
                    }
                }, new AgentLoopEngine.ConfirmationHandler() {
                    @Override public boolean confirm(String toolName, String argumentsJson) {
                        return askConfirmation(toolName, argumentsJson);
                    }
                });
                runOnUiThread(new Runnable() {
                    @Override public void run() {
                        if (finished.cancelled) {
                            answerTv.setText("Остановлено.");
                        } else if (!finished.error.isEmpty()) {
                            answerTv.setText(finished.error);
                        } else {
                            answerTv.setText((finished.stoppedByStepLimit ? "[достигнут лимит шагов]\n\n" : "") + finished.text);
                            if (!finished.text.isEmpty()) rememberTurn(task, finished.text);
                        }
                        setRunning(false);
                    }
                });
            }
        });
    }

    /** Добавляет обмен в историю (только текст задачи и ответа, без результатов инструментов). */
    private void rememberTurn(String task, String answer) {
        history.add(new String[]{"user", truncate(task, MAX_HISTORY_CHARS)});
        history.add(new String[]{"assistant", truncate(answer, MAX_HISTORY_CHARS)});
        while (history.size() > MAX_HISTORY_ENTRIES) {
            history.remove(0);
            history.remove(0);
        }
        updateStatus();
    }

    private void newDialog() {
        history.clear();
        logTv.setText("");
        answerTv.setText("");
        taskEt.setText("");
        updateStatus();
    }

    private int parseMaxSteps() {
        try {
            int value = Integer.parseInt(maxStepsEt.getText().toString().trim());
            return Math.max(1, Math.min(20, value));
        } catch (NumberFormatException invalid) {
            return 8;
        }
    }

    private void stopAgent() {
        cancelled = true;
        engine.cancelAll();
        webSearch.cancelAll();
        fetcher.cancelAll();
        McpClient client = activeMcpClient;
        if (client != null) client.cancelAll();
    }

    private void copyAnswer() {
        CharSequence answer = answerTv.getText();
        if (answer == null || answer.length() == 0) {
            Toast.makeText(this, "Ответа пока нет", Toast.LENGTH_SHORT).show();
            return;
        }
        ClipboardManager clipboard = (ClipboardManager) getSystemService(CLIPBOARD_SERVICE);
        if (clipboard != null) {
            clipboard.setPrimaryClip(ClipData.newPlainText("AI Council", answer));
            Toast.makeText(this, "Скопировано", Toast.LENGTH_SHORT).show();
        }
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
                        .setPositiveButton("Разрешить", new DialogInterface.OnClickListener() {
                            @Override public void onClick(DialogInterface d, int which) { allowed.set(true); latch.countDown(); }
                        })
                        .setNegativeButton("Отклонить", new DialogInterface.OnClickListener() {
                            @Override public void onClick(DialogInterface d, int which) { latch.countDown(); }
                        })
                        .setOnCancelListener(new DialogInterface.OnCancelListener() {
                            @Override public void onCancel(DialogInterface d) { latch.countDown(); }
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
        savePreferences();
        mcpBtn.setEnabled(false);
        pool.execute(new Runnable() {
            @Override public void run() {
                String message;
                try {
                    String host;
                    try { host = new java.net.URL(url).getHost(); } catch (Exception badUrl) { host = "mcp"; }
                    Map<String, String> headers = new HashMap<String, String>();
                    if (!token.isEmpty()) headers.put("Authorization", "Bearer " + token);
                    McpClient previous = activeMcpClient;
                    if (previous != null) previous.cancelAll();
                    McpClient client = new McpClient(host, url, headers);
                    activeMcpClient = client;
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

    // ---------- настройки и секреты ----------

    private void savePreferences() {
        SharedPreferences.Editor editor = getSharedPreferences(PREFS, MODE_PRIVATE).edit();
        editor.putString("endpoint", endpointEt.getText().toString().trim());
        editor.putString("model", modelEt.getText().toString().trim());
        editor.putString("mcp_url", mcpUrlEt.getText().toString().trim());
        editor.putString("max_steps", String.valueOf(parseMaxSteps()));
        boolean remember = rememberCb.isChecked();
        editor.putBoolean("remember", remember);
        saveSecret(editor, "s_api", remember ? keyEt.getText().toString().trim() : "");
        saveSecret(editor, "s_brave", remember ? braveEt.getText().toString().trim() : "");
        saveSecret(editor, "s_tavily", remember ? tavilyEt.getText().toString().trim() : "");
        saveSecret(editor, "s_mcp", remember ? mcpTokenEt.getText().toString().trim() : "");
        editor.apply();
    }

    /** Секрет пишется только в зашифрованном виде; при сбое шифрования не сохраняется ничего. */
    private static void saveSecret(SharedPreferences.Editor editor, String name, String plain) {
        if (plain == null || plain.isEmpty()) { editor.remove(name); return; }
        CouncilCrypto.ensureKey();
        String encrypted = CouncilCrypto.encrypt(plain);
        if (encrypted.isEmpty() || encrypted.equals(plain)) { editor.remove(name); return; }
        editor.putString(name, ENC + encrypted);
    }

    private static String loadSecret(SharedPreferences prefs, String name) {
        String stored = prefs.getString(name, "");
        if (stored == null || !stored.startsWith(ENC)) return "";
        String packed = stored.substring(ENC.length());
        String plain = CouncilCrypto.decrypt(packed);
        // decrypt() возвращает входную строку при ошибке — это не секрет.
        return plain.equals(packed) ? "" : plain;
    }

    // ---------- UI-помощники ----------

    private void updateStatus() {
        statusTv.setText("Инструментов: " + registry.size() + " · контекст диалога: " + history.size()
                + " сообщ. · действия, меняющие данные, и все MCP-инструменты требуют подтверждения");
    }

    private void setRunning(boolean running) {
        runBtn.setEnabled(!running);
        stopBtn.setEnabled(running);
        newChatBtn.setEnabled(!running);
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
        GradientDrawable fieldBg = new GradientDrawable();
        fieldBg.setColor(FIELD);
        fieldBg.setCornerRadius(dp(14));
        fieldBg.setStroke(dp(1), STROKE);
        et.setBackground(fieldBg);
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
        b.setTextColor(0xFF041A0E);
        b.setAllCaps(false);
        GradientDrawable btnBg = new GradientDrawable();
        btnBg.setColor(ACCENT);
        btnBg.setCornerRadius(dp(14));
        b.setBackground(btnBg);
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
        if (webSearch != null) webSearch.cancelAll();
        if (fetcher != null) fetcher.cancelAll();
        McpClient client = activeMcpClient;
        if (client != null) client.cancelAll();
        pool.shutdownNow();
        super.onDestroy();
    }
}
