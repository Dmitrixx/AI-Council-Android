package com.aicouncil.app;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.ClipData;
import android.content.ClipboardManager;
import android.content.DialogInterface;
import android.content.SharedPreferences;
import android.graphics.Color;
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
    private static final int BG = 0xFF06110B, SURFACE = 0xFF0D1B13, TEXT = 0xFFF0F7F1, MUTED = 0xFF91A99A, ACCENT = 0xFF45E58A;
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
    private TextView statusTv, logTv, answerTv, conversationTaskTv;
    private Button runBtn, stopBtn, mcpBtn, copyBtn, newChatBtn, settingsToggleBtn;
    private ScrollView scroll;
    private LinearLayout configPanel;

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
        boolean needsSetup = modelEt.getText().toString().trim().isEmpty();
        configPanel.setVisibility(needsSetup ? View.VISIBLE : View.GONE);
        settingsToggleBtn.setText(needsSetup ? "Настройте модель" : "⚙ Настройки");
        updateStatus();
    }

    private void buildUi() {
        final int pad = dp(16);
        final LinearLayout frame = new LinearLayout(this);
        frame.setOrientation(LinearLayout.VERTICAL);
        frame.setBackgroundColor(BG);

        scroll = new ScrollView(this);
        scroll.setFillViewport(true);
        scroll.setBackgroundColor(BG);
        final LinearLayout content = new LinearLayout(this);
        content.setOrientation(LinearLayout.VERTICAL);
        content.setPadding(pad, pad, pad, dp(12));
        scroll.addView(content, new ViewGroup.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        frame.addView(scroll, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f));

        LinearLayout header = new LinearLayout(this);
        header.setOrientation(LinearLayout.HORIZONTAL);
        header.setGravity(android.view.Gravity.CENTER_VERTICAL);
        LinearLayout brand = new LinearLayout(this);
        brand.setOrientation(LinearLayout.VERTICAL);
        TextView eyebrow = label("AI COUNCIL  ·  AGENTOS", 10, ACCENT);
        eyebrow.setLetterSpacing(0.12f);
        brand.addView(eyebrow);
        TextView title = label("AI Command Center", 25, TEXT);
        title.setTypeface(null, android.graphics.Typeface.BOLD);
        brand.addView(title);
        TextView subtitle = label("Команды · инструменты · автономный цикл", 12, MUTED);
        brand.addView(subtitle);
        header.addView(brand, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        settingsToggleBtn = button("⚙ Настройки", new View.OnClickListener() {
            @Override public void onClick(View v) {
                boolean visible = configPanel.getVisibility() == View.VISIBLE;
                configPanel.setVisibility(visible ? View.GONE : View.VISIBLE);
                settingsToggleBtn.setText(visible ? "⚙ Настройки" : "Скрыть настройки");
                if (!visible) scroll.post(new Runnable() {
                    @Override public void run() { scroll.smoothScrollTo(0, configPanel.getTop()); }
                });
            }
        });
        header.addView(settingsToggleBtn);
        content.addView(header);

        statusTv = label("", 12, MUTED);
        statusTv.setPadding(0, dp(5), 0, dp(12));
        content.addView(statusTv);

        configPanel = new LinearLayout(this);
        configPanel.setOrientation(LinearLayout.VERTICAL);
        configPanel.setPadding(dp(13), dp(12), dp(13), dp(13));
        configPanel.setBackground(panelBackground(0xFF0D1B13, 0xFF2B7B48, 18));
        content.addView(configPanel, withBottom(new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT), 14));
        configPanel.addView(label("INTEGRATIONS  ·  ПОДКЛЮЧЕНИЕ МОДЕЛИ", 10, ACCENT));
        configPanel.addView(label("OpenAI-совместимый API · требуется поддержка tool calling", 12, MUTED));

        endpointEt = field("HTTPS URL, например https://api.openai.com/v1", false, false);
        modelEt = field("Точное имя модели с поддержкой инструментов", false, false);
        keyEt = field("API-ключ (необязательно для локальных моделей)", true, false);
        configPanel.addView(endpointEt);
        configPanel.addView(modelEt);
        configPanel.addView(keyEt);

        configPanel.addView(label("WEB SEARCH  ·  НЕОБЯЗАТЕЛЬНЫЕ КЛЮЧИ", 10, ACCENT));
        braveEt = field("Brave Search API-ключ", true, false);
        tavilyEt = field("Tavily API-ключ", true, false);
        configPanel.addView(braveEt);
        configPanel.addView(tavilyEt);

        configPanel.addView(label("MCP CONNECTOR", 10, ACCENT));
        mcpUrlEt = field("HTTPS URL MCP-сервера", false, false);
        mcpTokenEt = field("Токен доступа MCP", true, false);
        configPanel.addView(mcpUrlEt);
        configPanel.addView(mcpTokenEt);
        mcpBtn = button("Подключить MCP", new View.OnClickListener() {
            @Override public void onClick(View v) { connectMcp(); }
        });
        configPanel.addView(mcpBtn);

        maxStepsEt = field("8", false, false);
        maxStepsEt.setInputType(InputType.TYPE_CLASS_NUMBER);
        configPanel.addView(label("ЛИМИТ ШАГОВ АГЕНТА · 1–20", 10, ACCENT));
        configPanel.addView(maxStepsEt);
        rememberCb = new CheckBox(this);
        rememberCb.setText("Запомнить ключи на устройстве (шифруются Android Keystore)");
        rememberCb.setTextColor(MUTED);
        rememberCb.setButtonTintList(android.content.res.ColorStateList.valueOf(ACCENT));
        configPanel.addView(rememberCb);
        Button saveConfig = button("Сохранить настройки", new View.OnClickListener() {
            @Override public void onClick(View v) {
                savePreferences();
                Toast.makeText(AgentActivity.this, "Настройки сохранены", Toast.LENGTH_SHORT).show();
                configPanel.setVisibility(View.GONE);
                settingsToggleBtn.setText("⚙ Настройки");
                updateStatus();
            }
        });
        configPanel.addView(saveConfig);

        LinearLayout taskCard = new LinearLayout(this);
        taskCard.setOrientation(LinearLayout.VERTICAL);
        taskCard.setPadding(dp(14), dp(13), dp(14), dp(13));
        taskCard.setBackground(panelBackground(0xFF0D1B13, 0xFF244631, 19));
        content.addView(taskCard, withBottom(new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT), 12));
        taskCard.addView(label("WORKFLOW  ·  ВАША КОМАНДА", 10, ACCENT));
        TextView pipeline = label("Команда → инструменты → проверка → результат", 13, TEXT);
        taskCard.addView(pipeline);
        conversationTaskTv = label("Здесь появится ваша команда.", 14, MUTED);
        conversationTaskTv.setPadding(dp(12), dp(11), dp(12), dp(11));
        conversationTaskTv.setBackground(panelBackground(0xFF12271A, 0xFF2B7B48, 14));
        taskCard.addView(conversationTaskTv, withTop(new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT), 10));

        LinearLayout stepsCard = new LinearLayout(this);
        stepsCard.setOrientation(LinearLayout.VERTICAL);
        stepsCard.setPadding(dp(14), dp(13), dp(14), dp(13));
        stepsCard.setBackground(panelBackground(0xFF0D1B13, 0xFF244631, 19));
        content.addView(stepsCard, withBottom(new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT), 12));
        stepsCard.addView(label("AGENT PIPELINE  ·  ШАГИ ВЫПОЛНЕНИЯ", 10, ACCENT));
        logTv = label("Ожидание команды…", 12, MUTED);
        logTv.setTextIsSelectable(true);
        logTv.setPadding(dp(10), dp(10), dp(10), dp(10));
        logTv.setBackground(panelBackground(0xFF09170F, 0xFF1C3927, 12));
        stepsCard.addView(logTv, withTop(new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT), 8));

        LinearLayout answerCard = new LinearLayout(this);
        answerCard.setOrientation(LinearLayout.VERTICAL);
        answerCard.setPadding(dp(14), dp(13), dp(14), dp(13));
        answerCard.setBackground(panelBackground(0xFF102619, 0xFF2B7B48, 19));
        content.addView(answerCard, withBottom(new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT), 12));
        answerCard.addView(label("AI RESPONSE  ·  ИТОГ АГЕНТА", 10, ACCENT));
        answerTv = label("Ответ появится здесь после завершения работы агента.", 15, TEXT);
        answerTv.setTextIsSelectable(true);
        answerCard.addView(answerTv, withTop(new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT), 7));

        LinearLayout resultRow = new LinearLayout(this);
        resultRow.setOrientation(LinearLayout.HORIZONTAL);
        copyBtn = button("Копировать ответ", new View.OnClickListener() {
            @Override public void onClick(View v) { copyAnswer(); }
        });
        newChatBtn = button("Новый диалог", new View.OnClickListener() {
            @Override public void onClick(View v) { newDialog(); }
        });
        resultRow.addView(copyBtn, new LinearLayout.LayoutParams(0, dp(48), 1f));
        resultRow.addView(newChatBtn, new LinearLayout.LayoutParams(0, dp(48), 1f));
        content.addView(resultRow);

        LinearLayout composer = new LinearLayout(this);
        composer.setOrientation(LinearLayout.VERTICAL);
        composer.setPadding(dp(12), dp(9), dp(12), dp(10));
        composer.setBackground(panelBackground(0xFF0B1A11, 0xFF244631, 20));
        taskEt = field("Введите команду для агента…", false, true);
        composer.addView(taskEt);
        LinearLayout actionRow = new LinearLayout(this);
        actionRow.setOrientation(LinearLayout.HORIZONTAL);
        runBtn = button("➤  Отправить команду", new View.OnClickListener() {
            @Override public void onClick(View v) { runAgent(); }
        });
        stopBtn = button("Стоп", new View.OnClickListener() {
            @Override public void onClick(View v) { stopAgent(); }
        });
        stopBtn.setEnabled(false);
        actionRow.addView(runBtn, new LinearLayout.LayoutParams(0, dp(48), 1f));
        actionRow.addView(stopBtn, new LinearLayout.LayoutParams(dp(82), dp(48)));
        composer.addView(actionRow);
        frame.addView(composer, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));

        setContentView(frame);
    }

    private LinearLayout.LayoutParams withTop(LinearLayout.LayoutParams params, int marginDp) {
        params.topMargin = dp(marginDp);
        return params;
    }

    private LinearLayout.LayoutParams withBottom(LinearLayout.LayoutParams params, int marginDp) {
        params.bottomMargin = dp(marginDp);
        return params;
    }

    private android.graphics.drawable.GradientDrawable panelBackground(int fill, int stroke, int radiusDp) {
        android.graphics.drawable.GradientDrawable drawable = new android.graphics.drawable.GradientDrawable();
        drawable.setColor(fill);
        drawable.setCornerRadius(dp(radiusDp));
        drawable.setStroke(dp(1), stroke);
        return drawable;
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
        conversationTaskTv.setText(task);
        logTv.setText("Запуск агентного конвейера…");
        answerTv.setText("Агент выполняет задачу. Здесь появится итоговый ответ.");
        configPanel.setVisibility(View.GONE);
        settingsToggleBtn.setText("⚙ Настройки");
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
        logTv.setText("Ожидание команды…");
        answerTv.setText("Ответ появится здесь после завершения работы агента.");
        conversationTaskTv.setText("Здесь появится ваша команда.");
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
        et.setBackground(panelBackground(SURFACE, 0xFF244631, 13));
        et.setPadding(dp(12), dp(10), dp(12), dp(10));
        et.setTextSize(14);
        et.setMinHeight(dp(multiline ? 88 : 48));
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
        b.setTextColor(0xFF052012);
        b.setAllCaps(false);
        b.setTextSize(12);
        b.setTypeface(null, android.graphics.Typeface.BOLD);
        b.setBackground(panelBackground(ACCENT, 0xFF5CF39B, 22));
        b.setMinHeight(dp(42));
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
