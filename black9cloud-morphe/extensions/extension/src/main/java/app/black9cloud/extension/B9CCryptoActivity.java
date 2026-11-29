package app.black9cloud.extension;

import android.app.Activity;
import android.content.Intent;
import android.content.SharedPreferences;
import android.graphics.Color;
import android.graphics.Typeface;
import android.graphics.drawable.Drawable;
import android.os.Bundle;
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
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.TextView;

import java.util.Arrays;

/**
 * The password screen of an app with the embedded encryption patch, shown inside the app on top
 * of its first activity, every time the app starts while its storage is locked.
 *
 * On the first launch it sets the password, on every later launch it asks for it. After the
 * configured number of wrong attempts the app exits. When the password is accepted, activities
 * of the app that ran while it was locked are recreated, so they load the decrypted data.
 *
 * The screen follows the BLACK 9 CLOUD design: pure black, no borders, a thin white line under
 * the field, thin white capitals, one light red line for the error, no dialog, no back: the back
 * gesture exits the app.
 */
public class B9CCryptoActivity extends Activity {

    /** Whether the launcher activity of the app is to be started once the app is unlocked. */
    static final String EXTRA_RELAUNCH = "app.black9cloud.extension.RELAUNCH";

    private static final int MIN_PASSWORD_LENGTH = 6;
    private static final int BLACK = Color.BLACK;
    private static final int WHITE = Color.WHITE;
    private static final int HINT = 0xFF8A8A8A;
    private static final int ERROR = 0xFFFF6B6B;
    private static final int BUSY = 0xFF777777;

    private final Handler handler = new Handler(Looper.getMainLooper());

    private SharedPreferences state;
    private boolean relaunch;
    private boolean firstLaunch;
    private boolean busy;
    private boolean leaving;
    private int wrongAttempts;
    private int maxAttempts = 10;

    private EditText passwordInput;
    private EditText confirmInput;
    private TextView unlockButton;
    private TextView errorText;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);

        state = B9CCrypto.state(this);
        firstLaunch = !state.contains(B9CCrypto.KEY_VERIFIER);
        relaunch = getIntent().getBooleanExtra(EXTRA_RELAUNCH, false);
        int configMax = readMaxAttempts();
        if (configMax > 0) {
            maxAttempts = configMax;
        }

        if (B9CCrypto.isUnlocked()) {
            // Another password screen may have been open at the same time and accepted already.
            finish();
            return;
        }

        Window window = getWindow();
        window.addFlags(WindowManager.LayoutParams.FLAG_FULLSCREEN);
        window.addFlags(WindowManager.LayoutParams.FLAG_SECURE);
        window.setStatusBarColor(BLACK);
        window.setNavigationBarColor(BLACK);
        window.setSoftInputMode(WindowManager.LayoutParams.SOFT_INPUT_STATE_VISIBLE);

        buildUi();
        showKeyboard();
    }

    private int readMaxAttempts() {
        java.util.Properties properties = B9CProps.read(this, "b9c_crypto.properties");
        return properties == null ? 10 : B9CProps.integer(properties, "maxWrongAttempts", 10);
    }

    private void buildUi() {
        float density = getResources().getDisplayMetrics().density;
        int padding = dp(24);

        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setGravity(Gravity.CENTER);
        root.setPadding(padding, padding * 2, padding, padding * 2);
        root.setBackgroundColor(BLACK);
        root.setFitsSystemWindows(true);

        ImageView emblem = new ImageView(this);
        int emblemId = B9CCrypto.resourceId(this, "b9c_dragon_outline", 0);
        if (emblemId == 0) {
            emblemId = B9CCrypto.resourceId(this, "b9c_emblem", 0);
        }
        if (emblemId != 0) {
            try {
                Drawable drawable = getResources().getDrawable(emblemId, getTheme());
                emblem.setImageDrawable(drawable);
                emblem.setAdjustViewBounds(true);
                LinearLayout.LayoutParams emblemParams = new LinearLayout.LayoutParams(dp(60), dp(60));
                root.addView(emblem, emblemParams);
            } catch (Exception ignored) {
                // The emblem is decorative. Without it the screen still works.
            }
        }

        passwordInput = passwordField(firstLaunch ? "CREATE MASTER PASSWORD" : "ENTER MASTER PASSWORD", !firstLaunch);
        root.addView(field(passwordInput, dp(44)));

        if (firstLaunch) {
            confirmInput = passwordField("CONFIRM PASSWORD", true);
            root.addView(field(confirmInput, dp(22)));
        }

        unlockButton = new TextView(this);
        unlockButton.setText(firstLaunch ? "SET" : "UNLOCK");
        unlockButton.setTextColor(WHITE);
        unlockButton.setTextSize(14f);
        unlockButton.setTypeface(Typeface.create("sans-serif-light", Typeface.NORMAL));
        unlockButton.setLetterSpacing(0.3f);
        unlockButton.setAllCaps(true);
        unlockButton.setGravity(Gravity.CENTER);
        unlockButton.setPadding(dp(16), dp(10), dp(16), dp(10));
        unlockButton.setAlpha(0.92f);
        unlockButton.setFocusable(true);
        unlockButton.setClickable(true);
        unlockButton.setOnClickListener(v -> onSubmit());
        unlockButton.setOnTouchListener((view, event) -> {
            view.setAlpha(event.getAction() == MotionEvent.ACTION_DOWN ? 1f : 0.92f);
            return false;
        });
        LinearLayout.LayoutParams unlockParams = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        unlockParams.topMargin = dp(30);
        root.addView(unlockButton, unlockParams);

        errorText = new TextView(this);
        errorText.setTextColor(ERROR);
        errorText.setTextSize(12f);
        errorText.setTypeface(Typeface.create("sans-serif-light", Typeface.NORMAL));
        errorText.setLetterSpacing(0.14f);
        errorText.setAllCaps(true);
        errorText.setGravity(Gravity.CENTER);
        errorText.setVisibility(View.GONE);
        LinearLayout.LayoutParams errorParams = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        errorParams.topMargin = dp(16);
        root.addView(errorText, errorParams);

        passwordInput.setOnEditorActionListener((view, actionId, event) -> {
            if (actionId == EditorInfo.IME_ACTION_DONE) {
                onSubmit();
                return true;
            }
            return false;
        });
        if (confirmInput != null) {
            confirmInput.setOnEditorActionListener((view, actionId, event) -> {
                if (actionId == EditorInfo.IME_ACTION_DONE) {
                    onSubmit();
                    return true;
                }
                return false;
            });
        }

        setContentView(root, new ViewGroup.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
    }

    private EditText passwordField(String hint, boolean last) {
        EditText field = new EditText(this);
        field.setHint(hint);
        field.setHintTextColor(HINT);
        field.setTextColor(WHITE);
        field.setTextSize(18f);
        field.setTypeface(Typeface.create("sans-serif-light", Typeface.NORMAL));
        field.setLetterSpacing(0.08f);
        field.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_VARIATION_PASSWORD);
        field.setSingleLine(true);
        field.setGravity(Gravity.CENTER);
        field.setPadding(0, dp(10), 0, dp(10));
        field.setImeOptions(last ? EditorInfo.IME_ACTION_DONE : EditorInfo.IME_ACTION_NEXT);
        field.setBackground(null);
        field.setHighlightColor(0x33FFFFFF);
        return field;
    }

    /** @return The field with a 1dp white line under it, the only border of the screen. */
    private LinearLayout field(EditText input, int topMargin) {
        LinearLayout container = new LinearLayout(this);
        container.setOrientation(LinearLayout.VERTICAL);
        container.addView(input, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        View line = new View(this);
        line.setBackgroundColor(WHITE);
        container.addView(line, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, Math.max(1, dp(1))));
        LinearLayout.LayoutParams params = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        params.topMargin = topMargin;
        container.setLayoutParams(params);
        return container;
    }

    private void showKeyboard() {
        passwordInput.post(() -> {
            passwordInput.requestFocus();
            InputMethodManager manager = getSystemService(InputMethodManager.class);
            if (manager != null) {
                manager.showSoftInput(passwordInput, InputMethodManager.SHOW_IMPLICIT);
            }
        });
    }

    private void onSubmit() {
        if (busy || leaving) {
            return;
        }

        String password = passwordInput.getText().toString();
        if (password.length() < MIN_PASSWORD_LENGTH) {
            showError("INVALID PASSWORD · AT LEAST " + MIN_PASSWORD_LENGTH + " CHARACTERS");
            return;
        }
        if (firstLaunch && !password.equals(confirmInput.getText().toString())) {
            showError("PASSWORDS DO NOT MATCH");
            return;
        }

        busy = true;
        unlockButton.setAlpha(0.5f);
        errorText.setTextColor(BUSY);
        errorText.setText(firstLaunch ? "SETTING PASSWORD…" : "UNLOCKING…");
        errorText.setVisibility(View.VISIBLE);

        char[] characters = password.toCharArray();
        new Thread(() -> {
            Boolean accepted;
            byte[] key;
            if (firstLaunch) {
                byte[] salt = B9CCrypto.randomBytes(16);
                key = B9CCrypto.deriveOrNull(characters, salt);
                accepted = key != null && setPassword(key, salt);
            } else {
                key = verify(characters);
                accepted = key != null;
            }
            Arrays.fill(characters, '\0');
            byte[] result = key;
            handler.post(() -> onDerived(accepted, result));
        }, "b9c-key").start();
    }

    private void onDerived(boolean accepted, byte[] key) {
        if (isFinishing() || isDestroyed()) {
            if (key != null) {
                Arrays.fill(key, (byte) 0);
            }
            return;
        }
        if (accepted && key != null) {
            B9CCrypto.unlock(key);
            B9CCrypto.onUnlocked(this, relaunch);
            setResult(RESULT_OK, new Intent().putExtra(EXTRA_RELAUNCH, relaunch));
            finish();
            return;
        }
        if (key != null) {
            Arrays.fill(key, (byte) 0);
        }
        if (firstLaunch) {
            busy = false;
            unlockButton.setAlpha(0.92f);
            showError("THIS DEVICE CANNOT DERIVE THE KEY");
            return;
        }

        wrongAttempts++;
        int remaining = maxAttempts - wrongAttempts;
        busy = false;
        unlockButton.setAlpha(0.92f);
        passwordInput.setText("");
        if (remaining <= 0) {
            leaving = true;
            showError("TOO MANY ATTEMPTS");
            handler.postDelayed(this::exitApp, 1200);
        } else {
            showError("INVALID PASSWORD" + (remaining <= 3 ? " · " + remaining + " ATTEMPTS LEFT" : ""));
        }
    }

    /** Stores the salt and the verifier of the key, so the password can be checked later. */
    private boolean setPassword(byte[] key, byte[] salt) {
        byte[] verifier = B9CCrypto.sha256OrNull(key);
        if (verifier == null) {
            return false;
        }
        return state.edit()
                .putString(B9CCrypto.KEY_SALT, B9CCrypto.encode(salt))
                .putString(B9CCrypto.KEY_VERIFIER, B9CCrypto.encode(verifier))
                .commit();
    }

    /**
     * @return The key when the password is the one that was set, null otherwise.
     */
    private byte[] verify(char[] password) {
        byte[] salt = currentSalt();
        byte[] verifier = currentVerifier();
        if (salt == null || verifier == null) {
            return null;
        }
        byte[] key = B9CCrypto.deriveOrNull(password, salt);
        if (key == null) {
            return null;
        }
        byte[] hash = B9CCrypto.sha256OrNull(key);
        boolean matches = hash != null && Arrays.equals(hash, verifier);
        if (!matches) {
            Arrays.fill(key, (byte) 0);
            return null;
        }
        return key;
    }

    private byte[] currentSalt() {
        String value = state.getString(B9CCrypto.KEY_SALT, null);
        return value == null ? null : B9CCrypto.decode(value);
    }

    private byte[] currentVerifier() {
        String value = state.getString(B9CCrypto.KEY_VERIFIER, null);
        return value == null ? null : B9CCrypto.decode(value);
    }

    private void showError(String message) {
        errorText.setTextColor(ERROR);
        errorText.setText(message);
        errorText.setVisibility(View.VISIBLE);
    }

    private void exitApp() {
        finishAndRemoveTask();
    }

    /** The back gesture exits the app: there is no way to stay without the password. */
    @Override
    public void onBackPressed() {
        exitApp();
    }

    private int dp(int value) {
        return Math.round(value * getResources().getDisplayMetrics().density);
    }

    @Override
    protected void onStart() {
        super.onStart();
        B9CCrypto.lockScreenStarted();
    }

    @Override
    protected void onStop() {
        super.onStop();
        B9CCrypto.lockScreenStopped();
    }

    @Override
    protected void onDestroy() {
        super.onDestroy();
        handler.removeCallbacksAndMessages(null);
        B9CCrypto.lockScreenDestroyed();
    }

    @Override
    protected void onResume() {
        super.onResume();
        // Two screens may have been started at once; the second one closes once one succeeded.
        if (B9CCrypto.isUnlocked()) {
            finish();
        }
    }
}
