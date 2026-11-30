package app.black9cloud.extension;

import android.app.Activity;
import android.content.Context;
import android.content.SharedPreferences;
import android.graphics.Color;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.os.Build;
import android.os.Handler;
import android.os.Looper;
import android.text.InputType;
import android.view.Gravity;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewGroup;
import android.view.Window;
import android.view.WindowManager;
import android.view.inputmethod.EditorInfo;
import android.view.inputmethod.InputMethodManager;
import android.widget.EditText;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;

import java.lang.ref.WeakReference;
import java.util.Arrays;

/**
 * The password screen of an app with the encrypted storage patch: the emblem, the name and the
 * tagline of BLACK 9 CLOUD over the password field, drawn on top of whatever activity of the app
 * is in front.
 *
 * It is a view inside the window of the app, not an activity of its own, because an activity that
 * is started while another one is still being created is the first thing some launchers and some
 * devices refuse to show, and then the app looks like it does not start at all. A view cannot be
 * refused: it is there as soon as the app draws its first frame.
 *
 * While the app is locked nothing else is reachable, so the screen is also what the app shows on
 * a cold start: the emblem, the name, the tagline, and the password. There is no separate intro.
 *
 * On the first launch it sets the password, on every later launch it asks for it. After the
 * configured number of wrong attempts the app exits. When the password is accepted, activities of
 * the app that ran while it was locked are recreated, so they load the decrypted data.
 */
final class B9CLockScreen {

    private static final int MIN_PASSWORD_LENGTH = 6;
    private static final int BLACK = Color.BLACK;
    private static final int WHITE = Color.WHITE;
    private static final int HINT = 0xFF8A8A8A;
    private static final int ERROR = 0xFFFF6B6B;
    private static final int BUSY = 0xFF777777;
    private static final int ACCENT = 0xFFC8102E;

    private static WeakReference<Activity> attached = new WeakReference<>(null);
    private static View screen;

    private B9CLockScreen() {
    }

    /** @return True if the password screen is on top of an activity of the app right now. */
    static boolean isShowing() {
        return screen != null && screen.getParent() != null;
    }

    /**
     * Draws the password screen on top of the activity, unless the app is unlocked already or the
     * screen is there.
     *
     * @return True if the screen is on top of the activity now.
     */
    static boolean attach(Activity activity) {
        if (B9CCrypto.isUnlocked()) {
            return false;
        }
        Activity current = attached.get();
        if (current == activity && isShowing()) {
            return true;
        }
        detach(current);

        ViewGroup parent = contentParent(activity);
        if (parent == null) {
            return false;
        }

        View view = build(activity);
        parent.addView(view, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
        screen = view;
        attached = new WeakReference<>(activity);

        // The keyboard must not cover the password field, whatever the app asked for.
        try {
            Window window = activity.getWindow();
            window.setSoftInputMode(WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE);
            if (Build.VERSION.SDK_INT >= 21) {
                window.setStatusBarColor(BLACK);
                window.setNavigationBarColor(BLACK);
            }
        } catch (Exception ignored) {
            // The window of the app cannot be changed: the field may sit under the keyboard.
        }
        return true;
    }

    /** Takes the password screen off the activity, if it is the one it is on. */
    static void detach(Activity activity) {
        View view = screen;
        if (view == null || (activity != null && attached.get() != activity)) {
            return;
        }
        ViewGroup parent = (ViewGroup) view.getParent();
        if (parent != null) {
            parent.removeView(view);
        }
        screen = null;
        attached.clear();
    }

    /** Takes the password screen off whatever activity it is on, which is what unlocking does. */
    static void detachAll() {
        detach(attached.get());
    }

    /** @return The view group that covers the whole window of the activity. */
    private static ViewGroup contentParent(Activity activity) {
        try {
            View content = activity.findViewById(android.R.id.content);
            if (content instanceof FrameLayout) {
                return (ViewGroup) content;
            }
            View decor = activity.getWindow().getDecorView();
            if (decor instanceof FrameLayout) {
                return (ViewGroup) decor;
            }
        } catch (Exception ignored) {
            // No window yet.
        }
        return null;
    }

    /** Builds the screen: emblem, name, tagline, the password field and the unlock button. */
    private static View build(Activity activity) {
        Context context = activity;
        java.util.Properties branding = B9CProps.read(context, "b9c_intro.properties");
        int background = backgroundColor(branding);
        float density = context.getResources().getDisplayMetrics().density;
        int padding = dp(context, 28);

        LinearLayout column = new LinearLayout(context);
        column.setOrientation(LinearLayout.VERTICAL);
        column.setGravity(Gravity.CENTER_HORIZONTAL);
        column.setPadding(padding, padding * 2, padding, padding * 2);
        column.setBackgroundColor(background);

        boolean dark = luminance(background) < 140;
        if (B9CProps.bool(branding, "emblem", true)) {
            ImageView emblem = new ImageView(context);
            emblem.setAdjustViewBounds(true);
            int size = Math.round(104 * density);
            LinearLayout.LayoutParams emblemParams = new LinearLayout.LayoutParams(size, size);
            emblemParams.bottomMargin = dp(context, 26);
            if (B9CEmblem.showOn(emblem,
                    dark ? "b9c_dragon_outline" : "b9c_dragon",
                    dark ? "b9c_dragon" : "b9c_dragon_outline", dark)) {
                column.addView(emblem, emblemParams);
            }
        }

        int ink = dark ? WHITE : BLACK;

        if (B9CProps.bool(branding, "name", true)) {
            column.addView(label(context, "BLACK 9 CLOUD", ink, 13f, 0.42f, 0));
        }

        if (B9CProps.bool(branding, "tagline", true)) {
            column.addView(label(context, B9CProps.string(branding, "taglineText", "STEALTHY \u2022 CRUEL"),
                    ACCENT, 10f, 0.42f, dp(context, 8)));
        }

        View rule = new View(context);
        rule.setBackgroundColor(dark ? 0x22FFFFFF : 0x22000000);
        LinearLayout.LayoutParams ruleParams = new LinearLayout.LayoutParams(dp(context, 56), Math.max(1, dp(context, 1)));
        ruleParams.topMargin = dp(context, 30);
        ruleParams.bottomMargin = dp(context, 30);
        column.addView(rule, ruleParams);

        State state = new State(context);
        EditText password = field(context, state.firstLaunch ? "CREATE MASTER PASSWORD" : "ENTER MASTER PASSWORD", ink);
        int keyboardDelay = (int) Math.max(0L, Math.min(2000L,
                B9CProps.longer(branding, "durationMs", 250L)));
        column.addView(underlined(context, password, 0, ink), matchWrap());

        EditText confirm = null;
        if (state.firstLaunch) {
            confirm = field(context, "CONFIRM PASSWORD", ink);
            column.addView(underlined(context, confirm, dp(context, 18), ink), matchWrap());
        }

        TextView unlock = label(context, state.firstLaunch ? "SET PASSWORD" : "UNLOCK", ink, 13f, 0.3f, dp(context, 30));
        unlock.setGravity(Gravity.CENTER);
        unlock.setPadding(dp(context, 18), dp(context, 12), dp(context, 18), dp(context, 12));
        unlock.setBackground(pill(context));
        unlock.setClickable(true);
        unlock.setFocusable(true);
        LinearLayout.LayoutParams unlockParams = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        column.addView(unlock, unlockParams);

        TextView error = label(context, "", ERROR, 11f, 0.16f, dp(context, 16));
        error.setGravity(Gravity.CENTER);
        error.setVisibility(View.GONE);
        column.addView(error, matchWrap());

        Controller controller = new Controller(activity, state, password, confirm, unlock, error, keyboardDelay);
        unlock.setOnClickListener(v -> controller.submit());
        unlock.setOnTouchListener((view, event) -> {
            view.setAlpha(event.getAction() == MotionEvent.ACTION_DOWN ? 0.6f : 1f);
            return false;
        });
        TextView.OnEditorActionListener done = (view, actionId, event) -> {
            if (actionId == EditorInfo.IME_ACTION_DONE) {
                controller.submit();
                return true;
            }
            return false;
        };
        password.setOnEditorActionListener(done);
        if (confirm != null) {
            confirm.setOnEditorActionListener(done);
        }
        controller.focus();

        ScrollView scroll = new ScrollView(context);
        scroll.setBackgroundColor(background);
        scroll.setFillViewport(true);
        // Clickable, so that a touch that is not a scroll is swallowed here and never reaches
        // the activity of the app underneath, which must not be usable without the password.
        scroll.setClickable(true);
        scroll.setLongClickable(true);
        scroll.setFocusable(false);
        scroll.addView(column, new ScrollView.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        scroll.setOnTouchListener((view, event) -> {
            controller.hideKeyboard();
            return false;
        });
        return scroll;
    }

    /** @return How light a colour is, from 0 for black to 255 for white. */
    private static int luminance(int color) {
        return (Color.red(color) * 299 + Color.green(color) * 587 + Color.blue(color) * 114) / 1000;
    }

    /** @return The background the intro screen patch asks for, black when it asks for none. */
    private static int backgroundColor(java.util.Properties branding) {
        try {
            return Color.parseColor(B9CProps.string(branding, "bgColor", "#000000"));
        } catch (Exception ignored) {
            return BLACK;
        }
    }

    private static TextView label(Context context, String text, int color, float size,
            float spacing, int topMargin) {
        TextView view = new TextView(context);
        view.setText(text);
        view.setTextColor(color);
        view.setTextSize(size);
        view.setTypeface(Typeface.create("sans-serif-light", Typeface.NORMAL));
        view.setLetterSpacing(spacing);
        view.setAllCaps(true);
        LinearLayout.LayoutParams params = matchWrap();
        params.topMargin = topMargin;
        view.setLayoutParams(params);
        return view;
    }

    private static EditText field(Context context, String hint, int ink) {
        EditText field = new EditText(context);
        field.setHint(hint);
        field.setHintTextColor(HINT);
        field.setTextColor(ink);
        field.setTextSize(17f);
        field.setTypeface(Typeface.create("sans-serif-light", Typeface.NORMAL));
        field.setLetterSpacing(0.1f);
        field.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_VARIATION_PASSWORD);
        field.setSingleLine(true);
        field.setGravity(Gravity.CENTER);
        field.setPadding(0, dp(context, 12), 0, dp(context, 12));
        field.setImeOptions(EditorInfo.IME_ACTION_DONE);
        field.setBackground(null);
        field.setHighlightColor(0x33FFFFFF);
        return field;
    }

    /** @return The field with a hairline under it, the only border of the screen. */
    private static View underlined(Context context, EditText field, int topMargin, int ink) {
        LinearLayout box = new LinearLayout(context);
        box.setOrientation(LinearLayout.VERTICAL);
        box.addView(field, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));

        View line = new View(context);
        line.setBackgroundColor(ink);
        box.addView(line, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, Math.max(1, dp(context, 1))));

        LinearLayout.LayoutParams params = matchWrap();
        params.topMargin = topMargin;
        box.setLayoutParams(params);
        return box;
    }

    private static GradientDrawable pill(Context context) {
        GradientDrawable pill = new GradientDrawable();
        pill.setShape(GradientDrawable.RECTANGLE);
        pill.setCornerRadius(dp(context, 2));
        pill.setColor(Color.argb(28, 255, 255, 255));
        return pill;
    }

    private static LinearLayout.LayoutParams matchWrap() {
        return new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
    }

    private static int dp(Context context, int value) {
        return Math.round(value * context.getResources().getDisplayMetrics().density);
    }

    /** What the screen needs to know about the password of the app. */
    private static final class State {
        final SharedPreferences preferences;
        final boolean firstLaunch;
        final int maxAttempts;
        int wrongAttempts;
        boolean busy;

        State(Context context) {
            preferences = B9CCrypto.state(context);
            firstLaunch = !preferences.contains(B9CCrypto.KEY_VERIFIER);
            int config = 10;
            java.util.Properties properties = B9CProps.read(context, "b9c_crypto.properties");
            if (properties != null) {
                config = B9CProps.integer(properties, "maxWrongAttempts", 10);
            }
            maxAttempts = config > 0 ? config : 10;
        }

        byte[] salt() {
            String value = preferences.getString(B9CCrypto.KEY_SALT, null);
            return value == null ? null : B9CCrypto.decode(value);
        }

        byte[] verifier() {
            String value = preferences.getString(B9CCrypto.KEY_VERIFIER, null);
            return value == null ? null : B9CCrypto.decode(value);
        }
    }

    /** Checks the password, unlocks the app, and keeps count of the wrong attempts. */
    private static final class Controller {

        private final Activity activity;
        private final State state;
        private final EditText password;
        private final EditText confirm;
        private final TextView unlock;
        private final TextView error;
        private final int keyboardDelay;
        private final Handler handler = new Handler(Looper.getMainLooper());

        Controller(Activity activity, State state, EditText password, EditText confirm,
                TextView unlock, TextView error, int keyboardDelay) {
            this.activity = activity;
            this.state = state;
            this.password = password;
            this.confirm = confirm;
            this.unlock = unlock;
            this.error = error;
            this.keyboardDelay = keyboardDelay;
        }

        void focus() {
            password.requestFocus();
            password.postDelayed(() -> {
                InputMethodManager manager = activity.getSystemService(InputMethodManager.class);
                if (manager != null && isAttached()) {
                    manager.showSoftInput(password, InputMethodManager.SHOW_IMPLICIT);
                }
            }, keyboardDelay);
        }

        void hideKeyboard() {
            InputMethodManager manager = activity.getSystemService(InputMethodManager.class);
            if (manager != null) {
                manager.hideSoftInputFromWindow(password.getWindowToken(), 0);
            }
        }

        void submit() {
            if (state.busy) {
                return;
            }

            String value = password.getText().toString();
            if (value.length() < MIN_PASSWORD_LENGTH) {
                fail("AT LEAST " + MIN_PASSWORD_LENGTH + " CHARACTERS");
                return;
            }
            if (state.firstLaunch && !value.equals(confirm.getText().toString())) {
                fail("PASSWORDS DO NOT MATCH");
                return;
            }

            state.busy = true;
            unlock.setAlpha(0.5f);
            error.setTextColor(BUSY);
            error.setText(state.firstLaunch ? "SETTING PASSWORD\u2026" : "UNLOCKING\u2026");
            error.setVisibility(View.VISIBLE);

            char[] characters = value.toCharArray();
            new Thread(() -> {
                byte[] key;
                boolean accepted;
                if (state.firstLaunch) {
                    byte[] salt = B9CCrypto.randomBytes(16);
                    key = B9CCrypto.deriveOrNull(characters, salt);
                    accepted = key != null && setPassword(key, salt);
                } else {
                    key = verify(characters);
                    accepted = key != null;
                }
                Arrays.fill(characters, '\0');
                byte[] result = key;
                handler.post(() -> derived(accepted, result));
            }, "b9c-key").start();
        }

        /** Stores the salt and the verifier of the key, so the password can be checked later. */
        private boolean setPassword(byte[] key, byte[] salt) {
            byte[] verifier = B9CCrypto.sha256OrNull(key);
            if (verifier == null) {
                return false;
            }
            return state.preferences.edit()
                    .putString(B9CCrypto.KEY_SALT, B9CCrypto.encode(salt))
                    .putString(B9CCrypto.KEY_VERIFIER, B9CCrypto.encode(verifier))
                    .commit();
        }

        /** @return The key when the password is the one that was set, null otherwise. */
        private byte[] verify(char[] value) {
            byte[] salt = state.salt();
            byte[] verifier = state.verifier();
            if (salt == null || verifier == null) {
                return null;
            }
            byte[] key = B9CCrypto.deriveOrNull(value, salt);
            if (key == null) {
                return null;
            }
            byte[] hash = B9CCrypto.sha256OrNull(key);
            if (hash == null || !Arrays.equals(hash, verifier)) {
                Arrays.fill(key, (byte) 0);
                return null;
            }
            return key;
        }

        private void derived(boolean accepted, byte[] key) {
            if (!isAttached()) {
                if (key != null) {
                    Arrays.fill(key, (byte) 0);
                }
                return;
            }
            if (accepted && key != null) {
                state.busy = false;
                B9CLockScreen.detachAll();
                B9CCrypto.unlock(key);
                B9CCrypto.onUnlocked(activity, false);
                if (activity instanceof B9CSettingsActivity) {
                    // The menu drew its locked screen under this one: draw the real menu now.
                    activity.getIntent().removeExtra(B9CSettingsActivity.EXTRA_ACTION);
                    activity.recreate();
                }
                return;
            }
            if (key != null) {
                Arrays.fill(key, (byte) 0);
            }
            if (state.firstLaunch) {
                state.busy = false;
                unlock.setAlpha(1f);
                fail("THIS DEVICE CANNOT DERIVE THE KEY");
                return;
            }

            state.busy = false;
            unlock.setAlpha(1f);
            password.setText("");
            state.wrongAttempts++;
            int remaining = state.maxAttempts - state.wrongAttempts;
            if (remaining <= 0) {
                fail("TOO MANY ATTEMPTS");
                handler.postDelayed(() -> {
                    try {
                        activity.finishAffinity();
                    } catch (Exception ignored) {
                        // The app is closing already.
                    }
                }, 1200);
                return;
            }
            fail(remaining <= 3 ? "INVALID PASSWORD \u00b7 " + remaining + " LEFT" : "INVALID PASSWORD");
        }

        private boolean isAttached() {
            return screen != null && screen.getParent() != null && attached.get() == activity;
        }

        private void fail(String message) {
            error.setTextColor(ERROR);
            error.setText(message);
            error.setVisibility(View.VISIBLE);
        }
    }
}
