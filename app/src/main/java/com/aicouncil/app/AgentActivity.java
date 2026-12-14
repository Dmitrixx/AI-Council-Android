package com.aicouncil.app;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.ClipData;
import android.content.ClipboardManager;
import android.content.DialogInterface;
import android.content.SharedPreferences;
import android.content.Intent;
import com.aicouncil.app.ui.dashboard.AgentOSWorkspaceStore;
import com.aicouncil.app.runtime.AgentOSRuntimeRepository;
import com.aicouncil.app.runtime.RunStateMachine;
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
    private static final int BG = 0xFF06110B, SURFACE = 0xFF0D1B13, TEXT = 0xFFF0F7F1, MUTED = 0xFF91A99A, ACCENT = 0xFF45E58A;
    private static final int CARD = 0xFF0D1B13, CARD_RAISED = 0xFF12271A, STROKE = 0xFF244631;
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
    private AgentOSWorkspaceStore.AgentProfile agentOsProfile;
    private boolean agentOsManagedRun;
    private String agentOsTaskId = "";
    private String agentOsRunId = "";
    private volatile boolean agentExecutionActive = false;
    private boolean applyingSharedCredentials = false;
    private boolean usingSharedApiKey = false;
    private boolean usingSharedBraveKey = false;
    private boolean usingSharedTavilyKey = false;
    private int sharedProviderSlot = -1;

    private EditText endpointEt, modelEt, keyEt, braveEt, tavilyEt, mcpUrlEt, mcpTokenEt, maxStepsEt, taskEt;
    private CheckBox rememberCb;
    private TextView statusTv, logTv, answerTv;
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

        Intent launch = getIntent();
        if (launch != null) {
            agentOsManagedRun = launch.getBooleanExtra("agentos_managed_run", false);
            String incomingId = launch.getStringExtra("agentos_task_id");
            agentOsTaskId = incomingId == null ? "" : incomingId;
            String incomingRunId = launch.getStringExtra("agentos_run_id");
            agentOsRunId = incomingRunId == null ? "" : incomingRunId;
            String profileId = launch.getStringExtra("agentos_profile_id");
            if (profileId != null && !profileId.trim().isEmpty()) {
                agentOsProfile = AgentOSWorkspaceStore.getProfile(this, profileId);
                if (agentOsProfile != null && !agentOsProfile.getModelOverride().trim().isEmpty()) {
                    modelEt.setText(agentOsProfile.getModelOverride());
                }
            }
            String incomingTask = launch.getStringExtra("agentos_task_prompt");
            if (incomingTask != null && !incomingTask.trim().isEmpty()) taskEt.setText(incomingTask);
        }
        applySharedProviderDefaults();
        applySharedSearchCredentials();
        attachSharedCredentialWatchers();
        boolean showConfig = modelEt.getText().toString().trim().isEmpty();
        configPanel.setVisibility(showConfig ? View.VISIBLE : View.GONE);
        settingsToggleBtn.setText(showConfig ? "Настройте модель" : "⚙ Настройки");
        updateStatus();
        if (launch != null && launch.getBooleanExtra("agentos_auto_run", false)
                && !taskEt.getText().toString().trim().isEmpty()
                && !modelEt.getText().toString().trim().isEmpty()) {
            taskEt.postDelayed(new Runnable() {
                @Override public void run() {
                    if (!isFinishing()) runAgent();
                }
            }, 250L);
        }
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
        content.setOnApplyWindowInsetsListener(new View.OnApplyWindowInsetsListener() {
            @Override public WindowInsets onApplyWindowInsets(View v, WindowInsets insets) {
                content.setPadding(pad, pad + insets.getSystemWindowInsetTop(), pad,
                        dp(12) + insets.getSystemWindowInsetBottom());
                return insets;
            }
        });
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
        TextView title = label("AI Command Center", 24, TEXT);
        title.setTypeface(null, android.graphics.Typeface.BOLD);
        brand.addView(title);
        brand.addView(label("Команды · инструменты · автономный цикл", 12, MUTED));
        header.addView(brand, new LinearLayout.LayoutParams(0,
                ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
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
        configPanel.setBackground(panelBackground(CARD, 0xFF2B7B48, 18));
        content.addView(configPanel, withBottom(configPanel, 14));
        configPanel.addView(label("INTEGRATIONS  ·  ПОДКЛЮЧЕНИЕ МОДЕЛИ", 10, ACCENT));
        configPanel.addView(label("OpenAI-совместимый API · поддержка tool calling", 12, MUTED));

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

        configPanel.addView(label("ЛИМИТ ШАГОВ АГЕНТА  ·  1–20", 10, ACCENT));
        maxStepsEt = field("8", false, false);
        maxStepsEt.setInputType(InputType.TYPE_CLASS_NUMBER);
        configPanel.addView(maxStepsEt);
        rememberCb = new CheckBox(this);
        rememberCb.setText("Запомнить ключи на устройстве (шифруются Android Keystore)");
        rememberCb.setTextColor(MUTED);
        rememberCb.setButtonTintList(android.content.res.ColorStateList.valueOf(ACCENT));
        configPanel.addView(rememberCb);
        configPanel.addView(button("Сохранить настройки", new View.OnClickListener() {
            @Override public void onClick(View v) {
                savePreferences();
                configPanel.setVisibility(View.GONE);
                settingsToggleBtn.setText("⚙ Настройки");
                updateStatus();
                Toast.makeText(AgentActivity.this, "Настройки сохранены", Toast.LENGTH_SHORT).show();
            }
        }));

        LinearLayout workflowCard = card(CARD, 0xFF244631, 19);
        content.addView(workflowCard, withBottom(workflowCard, 12));
        workflowCard.addView(label("WORKFLOW  ·  ВАША КОМАНДА", 10, ACCENT));
        workflowCard.addView(label("Команда → инструменты → проверка → результат", 13, TEXT));
        taskEt = field("Введите команду для агента…", false, true);
        taskEt.setMinLines(3);
        workflowCard.addView(taskEt);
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
        workflowCard.addView(actionRow);

        LinearLayout stepsCard = card(CARD, STROKE, 19);
        content.addView(stepsCard, withBottom(stepsCard, 12));
        stepsCard.addView(label("AGENT PIPELINE  ·  ШАГИ ВЫПОЛНЕНИЯ", 10, ACCENT));
        logTv = label("Ожидание команды…", 12, MUTED);
        logTv.setTextIsSelectable(true);
        logTv.setPadding(dp(10), dp(10), dp(10), dp(10));
        logTv.setBackground(panelBackground(0xFF09170F, 0xFF1C3927, 12));
        stepsCard.addView(logTv, withTop(logTv, 8));

        LinearLayout answerCard = card(CARD_RAISED, 0xFF2B7B48, 19);
        content.addView(answerCard, withBottom(answerCard, 12));
        answerCard.addView(label("AI RESPONSE  ·  ИТОГ АГЕНТА", 10, ACCENT));
        answerTv = label("Ответ появится здесь после завершения работы агента.", 15, TEXT);
        answerTv.setTextIsSelectable(true);
        answerCard.addView(answerTv, withTop(answerTv, 7));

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

        frame.setBackgroundColor(BG);
        setContentView(frame);
        if (android.os.Build.VERSION.SDK_INT >= 21) {
            getWindow().setStatusBarColor(BG);
            getWindow().setNavigationBarColor(BG);
        }
    }

    private LinearLayout card(int fill, int stroke, int radiusDp) {
        LinearLayout layout = new LinearLayout(this);
        layout.setOrientation(LinearLayout.VERTICAL);
        layout.setPadding(dp(13), dp(12), dp(13), dp(13));
        layout.setBackground(panelBackground(fill, stroke, radiusDp));
        return layout;
    }

    private LinearLayout.LayoutParams withTop(View view, int marginDp) {
        LinearLayout.LayoutParams params = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        params.topMargin = dp(marginDp);
        view.setLayoutParams(params);
        return params;
    }

    private LinearLayout.LayoutParams withBottom(View view, int marginDp) {
        LinearLayout.LayoutParams params = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        params.bottomMargin = dp(marginDp);
        view.setLayoutParams(params);
        return params;
    }

    private GradientDrawable panelBackground(int fill, int stroke, int radiusDp) {
        GradientDrawable drawable = new GradientDrawable();
        drawable.setColor(fill);
        drawable.setCornerRadius(dp(radiusDp));
        drawable.setStroke(dp(1), stroke);
        return drawable;
    }

    // ---------- запуск агента ----------

    private void runAgent() {
        final String task = taskEt.getText().toString().trim();
        final String endpoint = endpointEt.getText().toString().trim();
        final String configuredModel = modelEt.getText().toString().trim();
        final String model = agentOsProfile != null && !agentOsProfile.getModelOverride().trim().isEmpty()
                ? agentOsProfile.getModelOverride().trim() : configuredModel;
        final String key = keyEt.getText().toString().trim();
        if (task.isEmpty() || endpoint.isEmpty() || model.isEmpty()) {
            Toast.makeText(this, "Заполните адрес API, модель и задачу", Toast.LENGTH_SHORT).show();
            return;
        }
        savePreferences();

        // Ключи поиска могли измениться между запусками: перерегистрируем инструмент.
        registry.register(BuiltinTools.webSearch(webSearch,
                braveEt.getText().toString().trim(), tavilyEt.getText().toString().trim()));
        for (AgentOSWorkspaceStore.CustomIntegration hook : AgentOSWorkspaceStore.getIntegrations(this)) {
            if (hook.getEnabled()) registry.register(new UserWebhookTool(hook.getId(), hook.getName(), hook.getUrl()));
        }
        updateStatus();

        final AgentLoopEngine.Config cfg = new AgentLoopEngine.Config();
        cfg.endpoint = endpoint;
        cfg.model = model;
        if (agentOsProfile != null) {
            if (!agentOsProfile.getSystemPrompt().trim().isEmpty()) cfg.systemPrompt = agentOsProfile.getSystemPrompt();
            cfg.temperature = (double) agentOsProfile.getTemperature();
        }
        cfg.apiKey = key;
        cfg.sendAuthorization = !key.isEmpty();
        cfg.maxSteps = parseMaxSteps();
        cfg.history = new ArrayList<String[]>(history);

        cancelled = false;
        agentExecutionActive = true;
        logTv.setText("");
        answerTv.setText("");
        setRunning(true);
        pool.execute(new Runnable() {
            @Override public void run() {
                final AgentLoopEngine.Result finished = engine.run(cfg, task, new ChatCompletionsClient.Cancellation() {
                    @Override public boolean isCancelled() { return cancelled; }
                }, new AgentLoopEngine.Listener() {
                    @Override public void onStep(int step, int maxSteps) {
                        String line = "Шаг " + step + "/" + maxSteps;
                        log(line);
                        AgentOSWorkspaceStore.onAgentEvent(AgentActivity.this, "INFO", line);
                    }
                    @Override public void onToolCall(String toolName, String argumentsJson) {
                        String line = "→ " + toolName + " " + truncate(argumentsJson, 200);
                        log(line);
                        AgentOSWorkspaceStore.onAgentEvent(AgentActivity.this, "TOOL", line);
                    }
                    @Override public void onToolResult(String toolName, String output, boolean error) {
                        String line = (error ? "✗ " : "✓ ") + toolName + ": " + truncate(output.replace('\n', ' '), 300);
                        log(line);
                        AgentOSWorkspaceStore.onAgentEvent(AgentActivity.this, error ? "WARN" : "INFO", line);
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
                        agentExecutionActive = false;
                        if (agentOsManagedRun) {
                            AgentOSWorkspaceStore.finishAgentRun(
                                    AgentActivity.this, agentOsTaskId, task,
                                    finished.text, finished.error, finished.cancelled);
                        }
                        if (!agentOsRunId.isEmpty()) {
                            RunStateMachine.Status terminal = finished.cancelled
                                    ? RunStateMachine.Status.CANCELLED
                                    : (!finished.error.isEmpty()
                                        ? RunStateMachine.Status.FAILED
                                        : RunStateMachine.Status.COMPLETED);
                            AgentOSRuntimeRepository.finishRunAsync(
                                    AgentActivity.this, agentOsRunId, terminal,
                                    finished.text, finished.error);
                        }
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
                    AgentOSWorkspaceStore.markMcpConfigured(AgentActivity.this, url, tools.size());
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


    /** User-configured HTTPS webhook; every POST is gated by the existing confirmation dialog. */
    private static final class UserWebhookTool implements Tool {
        private final String id;
        private final String displayName;
        private final String endpoint;

        UserWebhookTool(String id, String displayName, String endpoint) {
            this.id = id == null ? "custom" : id.replaceAll("[^A-Za-z0-9_-]", "_");
            this.displayName = displayName == null ? "Custom webhook" : displayName;
            this.endpoint = endpoint == null ? "" : endpoint;
        }
        @Override public String name() {
            String value = "webhook_" + id;
            return value.length() > 64 ? value.substring(0, 64) : value;
        }
        @Override public String description() {
            return "Send a JSON POST to the user-configured HTTPS webhook '" + displayName
                    + "'. Use only when explicitly asked. Always request confirmation.";
        }
        @Override public org.json.JSONObject inputSchema() {
            try {
                org.json.JSONObject properties = new org.json.JSONObject();
                properties.put("payload", new org.json.JSONObject().put("type", "object")
                        .put("description", "JSON body to send to the configured endpoint"));
                return new org.json.JSONObject().put("type", "object").put("properties", properties)
                        .put("required", new org.json.JSONArray().put("payload")).put("additionalProperties", false);
            } catch (Exception ignored) { return new org.json.JSONObject(); }
        }
        @Override public boolean requiresConfirmation() { return true; }
        @Override public String execute(org.json.JSONObject arguments,
                ChatCompletionsClient.Cancellation cancellation) throws Exception {
            if (cancellation != null && cancellation.isCancelled()) return "Операция отменена.";
            if (!endpoint.startsWith("https://")) throw new IllegalArgumentException("Webhook must use HTTPS");
            org.json.JSONObject payload = arguments.optJSONObject("payload");
            if (payload == null) throw new IllegalArgumentException("payload must be a JSON object");
            byte[] body = payload.toString().getBytes(java.nio.charset.StandardCharsets.UTF_8);
            if (body.length > 65536) throw new IllegalArgumentException("Payload exceeds 64 KiB");
            java.net.HttpURLConnection connection =
                    (java.net.HttpURLConnection) new java.net.URL(endpoint).openConnection();
            connection.setRequestMethod("POST");
            connection.setConnectTimeout(10000);
            connection.setReadTimeout(12000);
            connection.setInstanceFollowRedirects(false);
            connection.setDoOutput(true);
            connection.setRequestProperty("Content-Type", "application/json; charset=utf-8");
            try {
                connection.getOutputStream().write(body);
                return "Webhook HTTP " + connection.getResponseCode();
            } finally { connection.disconnect(); }
        }
    }

    // ---------- настройки и секреты ----------

    /**
     * Reuses an already configured shared provider when the standalone Agent endpoint/model
     * have not been set. Credentials are decrypted in memory only and are not copied into
     * agent_prefs; the provider settings remain the single source of truth.
     */
    private void applySharedProviderDefaults() {
        ProviderConfigRepository.ProviderConfig primary =
                ProviderConfigRepository.getPrimaryProvider(this);
        if (primary == null) return;

        SharedPreferences agentPrefs = getSharedPreferences(PREFS, MODE_PRIVATE);
        boolean hasStandaloneModel = !agentPrefs.getString("model", "").trim().isEmpty();
        boolean profileOverridesModel = agentOsProfile != null
                && !agentOsProfile.getModelOverride().trim().isEmpty();
        String endpoint = endpointEt.getText().toString().trim();
        String model = modelEt.getText().toString().trim();

        // When the standalone Agent has no saved model, reuse a matching configured slot.
        // Preserve a manually entered non-default endpoint when it has no catalog match.
        if (!hasStandaloneModel) {
            boolean endpointIsDefault = endpoint.isEmpty()
                    || "https://api.openai.com/v1".equalsIgnoreCase(endpoint.replaceAll("/+$", ""));
            ProviderConfigRepository.ProviderConfig selected =
                    ProviderConfigRepository.findProviderByEndpoint(this, endpoint);
            if (selected == null && endpointIsDefault) selected = primary;
            if (selected != null) {
                applyingSharedCredentials = true;
                endpointEt.setText(selected.endpoint());
                if (!profileOverridesModel) modelEt.setText(selected.model());
                applyingSharedCredentials = false;
                endpoint = selected.endpoint();
                model = modelEt.getText().toString().trim();
            }
        }

        ProviderConfigRepository.ProviderConfig matching =
                ProviderConfigRepository.findProviderByEndpoint(this, endpoint);
        if (keyEt.getText().toString().trim().isEmpty()
                && matching != null && matching.hasApiKey() && matching.isSecretReadable()) {
            applyingSharedCredentials = true;
            keyEt.setText(matching.apiKeyForRequest());
            applyingSharedCredentials = false;
            usingSharedApiKey = true;
            sharedProviderSlot = matching.slotIndex();
        }
    }

    private void applySharedSearchCredentials() {
        ProviderConfigRepository.SearchCredentials credentials =
                ProviderConfigRepository.getSearchCredentials(this);
        if (braveEt.getText().toString().trim().isEmpty()
                && !credentials.braveKeyForRequest().isEmpty()) {
            applyingSharedCredentials = true;
            braveEt.setText(credentials.braveKeyForRequest());
            applyingSharedCredentials = false;
            usingSharedBraveKey = true;
        }
        if (tavilyEt.getText().toString().trim().isEmpty()
                && !credentials.tavilyKeyForRequest().isEmpty()) {
            applyingSharedCredentials = true;
            tavilyEt.setText(credentials.tavilyKeyForRequest());
            applyingSharedCredentials = false;
            usingSharedTavilyKey = true;
        }
    }

    private void attachSharedCredentialWatchers() {
        android.text.TextWatcher providerSelectionWatcher = new android.text.TextWatcher() {
            @Override public void beforeTextChanged(CharSequence s, int start, int count, int after) { }
            @Override public void onTextChanged(CharSequence s, int start, int before, int count) {
                if (applyingSharedCredentials || !usingSharedApiKey) return;
                applyingSharedCredentials = true;
                keyEt.setText("");
                applyingSharedCredentials = false;
                usingSharedApiKey = false;
                sharedProviderSlot = -1;
            }
            @Override public void afterTextChanged(android.text.Editable s) { }
        };
        endpointEt.addTextChangedListener(providerSelectionWatcher);
        modelEt.addTextChangedListener(providerSelectionWatcher);

        keyEt.addTextChangedListener(new android.text.TextWatcher() {
            @Override public void beforeTextChanged(CharSequence s, int start, int count, int after) { }
            @Override public void onTextChanged(CharSequence s, int start, int before, int count) {
                if (!applyingSharedCredentials) {
                    usingSharedApiKey = false;
                    sharedProviderSlot = -1;
                }
            }
            @Override public void afterTextChanged(android.text.Editable s) { }
        });
        braveEt.addTextChangedListener(new android.text.TextWatcher() {
            @Override public void beforeTextChanged(CharSequence s, int start, int count, int after) { }
            @Override public void onTextChanged(CharSequence s, int start, int before, int count) {
                if (!applyingSharedCredentials) usingSharedBraveKey = false;
            }
            @Override public void afterTextChanged(android.text.Editable s) { }
        });
        tavilyEt.addTextChangedListener(new android.text.TextWatcher() {
            @Override public void beforeTextChanged(CharSequence s, int start, int count, int after) { }
            @Override public void onTextChanged(CharSequence s, int start, int before, int count) {
                if (!applyingSharedCredentials) usingSharedTavilyKey = false;
            }
            @Override public void afterTextChanged(android.text.Editable s) { }
        });
    }

    private void savePreferences() {
        SharedPreferences.Editor editor = getSharedPreferences(PREFS, MODE_PRIVATE).edit();
        editor.putString("endpoint", endpointEt.getText().toString().trim());
        editor.putString("model", modelEt.getText().toString().trim());
        editor.putString("mcp_url", mcpUrlEt.getText().toString().trim());
        editor.putString("max_steps", String.valueOf(parseMaxSteps()));
        boolean remember = rememberCb.isChecked();
        editor.putBoolean("remember", remember);
        if (!usingSharedApiKey) {
            saveSecret(editor, "s_api", remember ? keyEt.getText().toString().trim() : "");
        }
        if (!usingSharedBraveKey) {
            saveSecret(editor, "s_brave", remember ? braveEt.getText().toString().trim() : "");
        }
        if (!usingSharedTavilyKey) {
            saveSecret(editor, "s_tavily", remember ? tavilyEt.getText().toString().trim() : "");
        }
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
        String source = usingSharedApiKey && sharedProviderSlot >= 0
                ? " · общий провайдер №" + (sharedProviderSlot + 1) : "";
        statusTv.setText("Инструментов: " + registry.size() + " · контекст диалога: " + history.size()
                + " сообщ." + source
                + " · действия, меняющие данные, и все MCP-инструменты требуют подтверждения");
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
        et.setBackground(panelBackground(SURFACE, STROKE, 13));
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
        if (agentOsManagedRun && agentExecutionActive && !agentOsRunId.isEmpty()) {
            AgentOSRuntimeRepository.interruptRunAsync(
                    this, agentOsRunId, "Agent screen destroyed before execution completed");
        }
        pool.shutdownNow();
        if (agentOsManagedRun && agentExecutionActive) {
            // Pause only this task; never recover another run through the legacy global pointer.
            AgentOSWorkspaceStore.pauseAgentRun(
                    this, agentOsTaskId, "Agent screen destroyed before completion");
        }
        super.onDestroy();
    }
}
