package com.pindrop;

import static com.pindrop.ui.Ui.*;

import android.content.Context;
import android.os.Bundle;
import android.text.InputType;
import android.text.method.PasswordTransformationMethod;
import android.view.View;
import android.widget.Button;
import android.widget.EditText;
import android.widget.FrameLayout;
import android.widget.HorizontalScrollView;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.Switch;
import android.widget.TextView;
import android.widget.Toast;
import com.pindrop.data.GameMode;
import com.pindrop.data.GameSettings;

/** Owns the Settings UI, unsaved draft state, and sticky Save footer. */
final class SettingsScreen {
    interface Callbacks {
        void onBack();
        void onSave(GameSettings settings, String token);
        void onOpenUrl(String url);
        String currentToken();
        GameState currentState();
    }

    private interface Selection { void choose(int index); }

    private final Context context;
    private final FrameLayout root;
    private final Callbacks callbacks;
    private ScrollView pageScroll;
    private Bundle settingsDraft;
    private GameSettings draftSettings;
    private EditText tokenInput;
    private Switch showTokenSwitch;

    SettingsScreen(Context context, FrameLayout root, Callbacks callbacks) {
        this.context = context;
        this.root = root;
        this.callbacks = callbacks;
    }

    void restoreDraft(Bundle savedDraft) {
        settingsDraft = savedDraft;
    }

    Bundle saveDraft() {
        rememberDraft();
        return settingsDraft;
    }

    void resetDraft() {
        settingsDraft = null;
        draftSettings = null;
    }

    void clear() {
        pageScroll = null;
        tokenInput = null;
        showTokenSwitch = null;
    }

    /*
     * Renders all game-configuration pill rows using GameSettings.with* helpers, dims
     * Live-only options when Practice mode is active, preserves unsaved token and Show-token
     * state via settingsDraft, and pins Save settings in a shared stickyFooter().
     *
     * Connects to: GameSettings.with*(), Ui.scrollPage(), Ui.stickyFooter(), choices(),
     * intChoices(), rememberDraft(), refresh(), MainActivity.render(), and Callbacks.
     */
    void show(GameState state) {
        if (draftSettings == null) draftSettings = state.settings;
        if (settingsDraft != null) {
            draftSettings = new GameSettings(
                    settingsDraft.getInt("rounds", 5),
                    settingsDraft.getInt("time", 60),
                    GameMode.valueOf(settingsDraft.getString("mode", "WORLD")),
                    settingsDraft.getBoolean("panorama"),
                    settingsDraft.getBoolean("practice", true));
        }
        boolean showToken = settingsDraft != null && settingsDraft.getBoolean("show_token", false);

        LinearLayout page = scrollPage(context, root, 24);
        pageScroll = (ScrollView) page.getParent();

        add(page, link(context, "←  Back", callbacks::onBack), 0);
        add(page, text(context, "Make it your journey.", 29, WHITE, true), 18);
        add(page, text(context, "A quick escape or a proper expedition.", 14, MUTED, false), 8);

        section(page, "PHOTO SOURCE", "Practice includes five bundled flat photos. Live uses Mapillary.");
        add(page, choices(new String[]{"Practice", "Live Mapillary"}, draftSettings.practice ? 0 : 1, -1, index -> {
            draftSettings = draftSettings.withPractice(index == 0);
            refresh();
        }), 10);

        section(page, "GAME LENGTH", draftSettings.practice ? "Choose 1, 3 or 5 practice rounds." : "Choose up to 20 live rounds.");
        int[] rounds = draftSettings.practice ? new int[]{1, 3, 5} : new int[]{1, 3, 5, 10, 20};
        add(page, intChoices(rounds, draftSettings.rounds, "", value -> {
            draftSettings = draftSettings.withRounds(value);
            refresh();
        }), 10);

        section(page, "TIME PER ROUND", "The clock starts when the street photo is visible.");
        add(page, intChoices(new int[]{30, 60, 90, 120, 180}, draftSettings.timeLimitSeconds, "s", value -> {
            draftSettings = draftSettings.withTimeLimit(value);
            refresh();
        }), 10);

        section(page, "HORIZON", draftSettings.practice
                ? "Practice explores worldwide locations."
                : "Nearby asks for location access only when you play.");
        add(page, choices(new String[]{"Worldwide", "Nearby · 50 km"}, draftSettings.mode == GameMode.WORLD ? 0 : 1,
                draftSettings.practice ? 1 : -1, index -> {
                    if (index == 1 && draftSettings.practice) {
                        Toast.makeText(context, "Nearby needs Live Mapillary photos.", Toast.LENGTH_SHORT).show();
                        return;
                    }
                    draftSettings = draftSettings.withMode(index == 0 ? GameMode.WORLD : GameMode.LOCAL);
                    refresh();
                }), 10);

        section(page, "STREET VIEW", "Drag to look around and pinch to zoom.");
        add(page, choices(new String[]{"Flat photos", "360° panoramas"}, draftSettings.panorama ? 1 : 0,
                draftSettings.practice ? 1 : -1, index -> {
                    if (index == 1 && draftSettings.practice) {
                        Toast.makeText(context, "360° views need live photos.", Toast.LENGTH_SHORT).show();
                        return;
                    }
                    draftSettings = draftSettings.withPanorama(index == 1);
                    refresh();
                }), 10);

        section(page, "MAPILLARY CLIENT TOKEN", "Stored on this device with Android Keystore encryption.");
        tokenInput = new EditText(context);
        tokenInput.setId(R.id.mapillary_token);
        tokenInput.setTextColor(WHITE);
        tokenInput.setHintTextColor(MUTED);
        tokenInput.setBackground(border(context, INK, MUTED));
        tokenInput.setPadding(dp(context, 14), dp(context, 12), dp(context, 14), dp(context, 12));
        tokenInput.setSingleLine(true);
        tokenInput.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_VARIATION_PASSWORD);
        tokenInput.setTransformationMethod(showToken ? null : PasswordTransformationMethod.getInstance());
        tokenInput.setHint("Mapillary client access token");
        tokenInput.setText(settingsDraft == null ? callbacks.currentToken() : settingsDraft.getString("token", callbacks.currentToken()));
        add(page, tokenInput, 12);

        showTokenSwitch = new Switch(context);
        showTokenSwitch.setText("Show token");
        showTokenSwitch.setTextColor(MUTED);
        showTokenSwitch.setChecked(showToken);
        showTokenSwitch.setOnCheckedChangeListener((v, checked) ->
                tokenInput.setTransformationMethod(checked ? null : PasswordTransformationMethod.getInstance()));
        add(page, showTokenSwitch, 10);

        add(page, link(context, "Get a token from Mapillary ↗", () -> callbacks.onOpenUrl("https://www.mapillary.com/dashboard/developers")), 8);

        LinearLayout footer = column(context);
        footer.setPadding(dp(context, 24), dp(context, 12), dp(context, 24), dp(context, 12));
        Button save = button(context, "Save settings", true, R.id.save_settings, () -> {
            String token = tokenInput.getText().toString().trim();
            if (!draftSettings.practice && token.isEmpty()) {
                tokenInput.setError("Add a client token or choose Practice.");
                tokenInput.requestFocus();
                return;
            }
            callbacks.onSave(draftSettings, token);
        });
        add(footer, save, 0);
        stickyFooter(context, root, page, 24, footer);
    }

    private void rememberDraft() {
        if (draftSettings == null) return;
        Bundle draft = new Bundle();
        draft.putInt("rounds", draftSettings.rounds);
        draft.putInt("time", draftSettings.timeLimitSeconds);
        draft.putString("mode", draftSettings.mode.name());
        draft.putBoolean("practice", draftSettings.practice);
        draft.putBoolean("panorama", draftSettings.panorama);
        draft.putString("token", tokenInput == null ? callbacks.currentToken() : tokenInput.getText().toString());
        draft.putBoolean("show_token", showTokenSwitch != null && showTokenSwitch.isChecked());
        settingsDraft = draft;
    }

    private void refresh() {
        int position = pageScroll == null ? 0 : pageScroll.getScrollY();
        rememberDraft();
        root.removeAllViews();
        show(callbacks.currentState());
        if (pageScroll != null) pageScroll.post(() -> pageScroll.scrollTo(0, position));
    }

    /*
     * Clears Android's default 88 dp button minWidth and matches minHeight (46 dp) to the
     * layout height so pill rows fit cleanly inside the page margins without clipping.
     *
     * Connects to: SettingsScreen.show() and intChoices().
     */
    private View choices(String[] labels, int selected, int disabledIndex, Selection selection) {
        HorizontalScrollView scroller = new HorizontalScrollView(context);
        scroller.setHorizontalScrollBarEnabled(false);
        scroller.setHorizontalFadingEdgeEnabled(true);
        scroller.setFadingEdgeLength(dp(context, 16));
        LinearLayout options = row(context);
        scroller.addView(options, new HorizontalScrollView.LayoutParams(-2, -2));
        for (int index = 0; index < labels.length; index++) {
            final int choice = index;
            Button view = button(context, labels[index], index == selected, View.NO_ID, () -> selection.choose(choice));
            view.setTextSize(13);
            view.setSingleLine(true);
            view.setMinWidth(0);
            view.setMinimumWidth(0);
            view.setMinHeight(dp(context, 46));
            view.setMinimumHeight(dp(context, 46));
            view.setPadding(dp(context, 12), dp(context, 8), dp(context, 12), dp(context, 8));
            view.setSelected(index == selected);
            if (index == disabledIndex) view.setAlpha(0.4f);
            LinearLayout.LayoutParams params = new LinearLayout.LayoutParams(-2, dp(context, 46));
            if (index < labels.length - 1) params.rightMargin = dp(context, 8);
            options.addView(view, params);
        }
        return scroller;
    }

    private View intChoices(int[] values, int current, String suffix, Selection selection) {
        String[] labels = new String[values.length];
        int selected = -1;
        for (int index = 0; index < values.length; index++) {
            labels[index] = values[index] + suffix;
            if (values[index] == current) selected = index;
        }
        return choices(labels, selected, -1, index -> selection.choose(values[index]));
    }

    private void section(LinearLayout page, String title, String description) {
        TextView heading = text(context, title, 11, MINT, true);
        heading.setLetterSpacing(.12f);
        add(page, heading, 26);
        add(page, text(context, description, 12, MUTED, false), 8);
    }
}