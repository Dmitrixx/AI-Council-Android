package com.aicouncil.app;

import androidx.test.ext.junit.runners.AndroidJUnit4;
import androidx.test.rule.ActivityTestRule;
import org.junit.Rule;
import org.junit.Test;
import org.junit.runner.RunWith;
import static androidx.test.espresso.Espresso.onView;
import static androidx.test.espresso.assertion.ViewAssertions.matches;
import static androidx.test.espresso.matcher.ViewMatchers.isDisplayed;
import static androidx.test.espresso.matcher.ViewMatchers.withText;

@RunWith(AndroidJUnit4.class)
public class ComposeDashboardSmokeTest {
    @Rule
    public final ActivityTestRule<com.aicouncil.app.ui.dashboard.ComposeDashboardActivity> activityRule =
            new ActivityTestRule<>(com.aicouncil.app.ui.dashboard.ComposeDashboardActivity.class);

    @Test
    public void rendersComposeDashboardAndCouncilComposition() {
        onView(withText("Ваш ИИ-штаб")).check(matches(isDisplayed()));
        onView(withText("Состав совета")).check(matches(isDisplayed()));
        onView(withText("Работа с материалами")).check(matches(isDisplayed()));
    }
}
