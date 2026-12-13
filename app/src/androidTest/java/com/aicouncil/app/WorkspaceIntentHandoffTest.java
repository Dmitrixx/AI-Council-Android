package com.aicouncil.app;

import android.content.Intent;
import android.widget.EditText;
import android.widget.Spinner;

import androidx.test.ext.junit.runners.AndroidJUnit4;
import androidx.test.platform.app.InstrumentationRegistry;
import androidx.test.rule.ActivityTestRule;

import org.junit.Rule;
import org.junit.Test;
import org.junit.runner.RunWith;

import java.lang.reflect.Field;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

/** Ensures the Compose task form reaches the existing provider/engine Activity intact. */
@RunWith(AndroidJUnit4.class)
public class WorkspaceIntentHandoffTest {
    @Rule
    public final ActivityTestRule<MainActivity> activityRule =
            new ActivityTestRule<>(MainActivity.class, true, false);

    @Test
    public void restoresTaskModeAndWebSearchFromComposeIntent() throws Exception {
        String task = "Проверь совместимость компонентов и сохрани вывод.";
        Intent launch = new Intent(
                InstrumentationRegistry.getInstrumentation().getTargetContext(),
                MainActivity.class
        );
        launch.putExtra("workspace_screen", 0);
        launch.putExtra("workspace_task", task);
        launch.putExtra("workspace_mode", 3);
        launch.putExtra("workspace_web_search", true);

        MainActivity activity = activityRule.launchActivity(launch);
        InstrumentationRegistry.getInstrumentation().runOnMainSync(() -> {
            try {
                Field promptField = MainActivity.class.getDeclaredField("prompt");
                promptField.setAccessible(true);
                EditText prompt = (EditText) promptField.get(activity);
                assertEquals(task, prompt.getText().toString());

                Field modeField = MainActivity.class.getDeclaredField("modeSpinner");
                modeField.setAccessible(true);
                Spinner mode = (Spinner) modeField.get(activity);
                assertEquals(3, mode.getSelectedItemPosition());

                Field webField = MainActivity.class.getDeclaredField("webSearchEnabled");
                webField.setAccessible(true);
                android.widget.CheckBox web = (android.widget.CheckBox) webField.get(activity);
                assertTrue(web.isChecked());

                assertEquals(0, activity.getSharedPreferences("settings", 0)
                        .getInt("selectedScreen", -1));
            } catch (ReflectiveOperationException failure) {
                throw new AssertionError("Compose workspace hand-off fields are missing", failure);
            }
        });
    }
}
