package com.aicouncil.app;

import android.content.Context;
import android.content.Intent;
import android.widget.LinearLayout;
import android.widget.TextView;
import android.widget.EditText;
import android.os.SystemClock;

import androidx.test.ext.junit.runners.AndroidJUnit4;
import androidx.test.platform.app.InstrumentationRegistry;
import androidx.test.rule.ActivityTestRule;

import org.json.JSONArray;
import org.json.JSONObject;
import org.junit.Rule;
import org.junit.Test;
import org.junit.runner.RunWith;

import java.lang.reflect.Field;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

/** The old detailed report remains available from the new Compose result card. */
@RunWith(AndroidJUnit4.class)
public class WorkspaceLatestResultDetailsTest {
    @Rule
    public final ActivityTestRule<MainActivity> activityRule =
            new ActivityTestRule<>(MainActivity.class, true, false);

    @Test
    public void restoresFullRoomAnswerAndLegacyExpertReportFromComposeSnapshot() throws Exception {
        Context context = InstrumentationRegistry.getInstrumentation().getTargetContext();
        String task = "Сравни варианты архитектуры";
        String fullResult = "ИТОГОВЫЙ ВЫВОД\n\nПервый вариант предпочтительнее.\n\nОтвет эксперта №1\nПолное обоснование из истории Room.";
        String boundedSnapshot = "Краткая копия ответа из SharedPreferences";
        long savedAt = 1765681200000L;

        JSONArray dialogue = new JSONArray();
        dialogue.put(new JSONObject().put("role", "user").put("content", task));
        dialogue.put(new JSONObject().put("role", "assistant").put("content", fullResult));
        JSONObject historyItem = new JSONObject();
        historyItem.put("task", task);
        historyItem.put("answer", fullResult);
        historyItem.put("mode", "🤝 Совет ИИ · 3 эксперта + координатор");
        historyItem.put("time", savedAt);
        historyItem.put("feedback", 0);
        historyItem.put("dialogue", dialogue);
        JSONArray history = new JSONArray();
        history.put(historyItem);

        // Prepare the same durable Room payload read by the real Activity.
        LocalDataStore store = new LocalDataStore(context);
        store.putString("history", history.toString());
        store.flush();
        store.close();

        context.getSharedPreferences("settings", Context.MODE_PRIVATE).edit()
                .putString("workspaceLatestTask", task)
                .putString("workspaceLatestResult", boundedSnapshot)
                .putInt("workspaceLatestMode", 1)
                .putLong("workspaceLatestTime", savedAt)
                .putString("workspaceLatestDialogue", "[]")
                .putBoolean("workspaceLatestFailed", false)
                .putBoolean("workspaceLatestInterrupted", false)
                .putBoolean("workspaceLatestFeedbackRecorded", false)
                .putBoolean("workspaceLatestFeedbackEligible", true)
                .commit();

        Intent launch = new Intent(context, MainActivity.class);
        launch.putExtra("workspace_screen", 0);
        launch.putExtra("workspace_open_latest_result", true);
        launch.putExtra("workspace_focus_followup", true);

        MainActivity activity = activityRule.launchActivity(launch);
        SystemClock.sleep(350L);
        InstrumentationRegistry.getInstrumentation().waitForIdleSync();
        InstrumentationRegistry.getInstrumentation().runOnMainSync(() -> {
            try {
                Field outputField = MainActivity.class.getDeclaredField("output");
                outputField.setAccessible(true);
                TextView output = (TextView) outputField.get(activity);
                assertEquals("The complete Room answer must replace its bounded snapshot",
                        fullResult, output.getText().toString());

                Field cardsField = MainActivity.class.getDeclaredField("resultCards");
                cardsField.setAccessible(true);
                LinearLayout cards = (LinearLayout) cardsField.get(activity);
                assertTrue("Detailed expert report must be restored", cards.getChildCount() > 0);

                Field taskField = MainActivity.class.getDeclaredField("lastCompletedTask");
                taskField.setAccessible(true);
                assertEquals(task, taskField.get(activity));

                Field modeField = MainActivity.class.getDeclaredField("lastCompletedMode");
                modeField.setAccessible(true);
                assertEquals(1, modeField.getInt(activity));

                Field followUpField = MainActivity.class.getDeclaredField("followUpInput");
                followUpField.setAccessible(true);
                EditText followUp = (EditText) followUpField.get(activity);
                assertTrue("Continue-dialogue route must focus the existing follow-up editor",
                        followUp.isShown() && followUp.hasFocus());
            } catch (ReflectiveOperationException failure) {
                throw new AssertionError("The detailed report could not be restored", failure);
            }
        });
    }
}
