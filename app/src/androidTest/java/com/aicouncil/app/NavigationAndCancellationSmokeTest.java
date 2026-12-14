package com.aicouncil.app;

import android.view.View;
import android.widget.Button;
import android.widget.TextView;

import androidx.test.ext.junit.runners.AndroidJUnit4;
import androidx.test.platform.app.InstrumentationRegistry;
import androidx.test.rule.ActivityTestRule;

import org.junit.Rule;
import org.junit.Test;
import org.junit.runner.RunWith;

import java.lang.reflect.Field;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

/**
 * Covers the legacy execution Activity's cancellation handler.
 *
 * Workspace navigation itself is covered by ComposeDashboardSemanticsTest.
 * The legacy Activity is intentionally not the launcher, so this test exercises
 * its real click listener directly instead of relying on Espresso window focus.
 */
@RunWith(AndroidJUnit4.class)
public class NavigationAndCancellationSmokeTest {
    @Rule
    public final ActivityTestRule<MainActivity> activityRule =
            new ActivityTestRule<>(MainActivity.class);

    @Test
    public void stopButtonSignalsUserCancellationAndDisablesRepeatTap() throws Exception {
        final boolean[] cancellationRequested = new boolean[1];
        final boolean[] stopEnabled = new boolean[1];
        final int[] stopVisibility = new int[1];
        final boolean[] clickHandled = new boolean[1];
        final String[] statusText = new String[1];

        InstrumentationRegistry.getInstrumentation().runOnMainSync(() -> {
            try {
                MainActivity activity = activityRule.getActivity();

                Field working = MainActivity.class.getDeclaredField("working");
                working.setAccessible(true);
                working.setBoolean(activity, true);

                Field cancellation = MainActivity.class.getDeclaredField("cancelRequested");
                cancellation.setAccessible(true);
                cancellation.setBoolean(activity, false);

                Field stopButtonField = MainActivity.class.getDeclaredField("stopButton");
                stopButtonField.setAccessible(true);
                Button stop = (Button) stopButtonField.get(activity);
                stop.setVisibility(View.VISIBLE);
                stop.setEnabled(true);
                stop.setAlpha(1f);

                Field statusField = MainActivity.class.getDeclaredField("status");
                statusField.setAccessible(true);
                TextView status = (TextView) statusField.get(activity);

                clickHandled[0] = stop.performClick();
                cancellationRequested[0] = cancellation.getBoolean(activity);
                stopEnabled[0] = stop.isEnabled();
                stopVisibility[0] = stop.getVisibility();
                statusText[0] = status.getText().toString();
            } catch (ReflectiveOperationException e) {
                throw new AssertionError("Cannot prepare cancellation smoke test", e);
            }
        });

        assertTrue("Stop button click listener must run", clickHandled[0]);
        assertTrue("Cancellation flag must be set", cancellationRequested[0]);
        assertEquals("Stop button must remain visible", View.VISIBLE, stopVisibility[0]);
        assertFalse("Stop button must disable repeat taps", stopEnabled[0]);
        assertEquals("■  Остановка запрошена…", statusText[0]);
    }
}
