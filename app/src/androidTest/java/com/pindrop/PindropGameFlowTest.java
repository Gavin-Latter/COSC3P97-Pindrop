package com.pindrop;

import android.view.View;
import androidx.test.core.app.ActivityScenario;
import androidx.test.ext.junit.runners.AndroidJUnit4;
import com.pindrop.data.GameMode;
import com.pindrop.data.GameSettings;
import com.pindrop.platform.SettingsStore;
import java.util.concurrent.atomic.AtomicBoolean;
import org.junit.After;
import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import static androidx.test.espresso.Espresso.onView;
import static androidx.test.espresso.action.ViewActions.click;
import static androidx.test.espresso.action.ViewActions.scrollTo;
import static androidx.test.espresso.assertion.ViewAssertions.matches;
import static androidx.test.espresso.matcher.ViewMatchers.isDisplayed;
import static androidx.test.espresso.matcher.ViewMatchers.isEnabled;
import static androidx.test.espresso.matcher.ViewMatchers.withId;
import static androidx.test.espresso.matcher.ViewMatchers.withText;

/** Completes a native-view practice game, including Activity recreation after placing a pin. */
@RunWith(AndroidJUnit4.class)
public class PindropGameFlowTest {
    private TestSupport.PreferenceSnapshot preferences;
    private ActivityScenario<MainActivity> scenario;
    @Before public void preparePractice() {
        preferences = new TestSupport.PreferenceSnapshot(TestSupport.app());
        new SettingsStore(TestSupport.app()).saveSettings(new GameSettings(1, 60, GameMode.WORLD, false, true));
    }
    @After public void cleanup() {
        try { if (scenario != null) scenario.close(); }
        finally { if (preferences != null) preferences.close(); }
    }

    @Test public void playerPinsRecreatesAndFinishesExpedition() {
        scenario = ActivityScenario.launch(MainActivity.class);
        onView(withId(R.id.start_game)).check(matches(isDisplayed())).perform(click());
        waitEnabled(R.id.open_map);
        onView(withId(R.id.open_map)).perform(click());
        onView(withText("Pin center")).perform(click());
        onView(withId(R.id.submit_guess)).check(matches(isEnabled()));
        scenario.recreate();
        waitEnabled(R.id.submit_guess);
        onView(withId(R.id.submit_guess)).perform(click());
        waitEnabled(R.id.next_round);
        onView(withId(R.id.next_round)).perform(scrollTo(), click());
        onView(withId(R.id.final_score)).perform(scrollTo()).check(matches(isDisplayed()));
        onView(withText("Back to home")).perform(scrollTo(), click());
        onView(withId(R.id.start_game)).check(matches(isDisplayed()));
    }
    private void waitEnabled(int id) {
        TestSupport.await(() -> {
            AtomicBoolean ready = new AtomicBoolean(false);
            scenario.onActivity(activity -> {
                View view = activity.findViewById(id);
                ready.set(view != null && view.isEnabled() && view.isShown());
            });
            return ready.get();
        }, 20_000, "Native view never became ready: " + id);
    }
}
