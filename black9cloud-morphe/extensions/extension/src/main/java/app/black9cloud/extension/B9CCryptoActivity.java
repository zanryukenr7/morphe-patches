package app.black9cloud.extension;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.graphics.Color;
import android.os.Bundle;
import android.text.InputType;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.Button;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.TextView;
import android.widget.Toast;

import java.util.Arrays;

/**
 * The password screen of an app with the embedded encryption patch.
 *
 * On the first launch it sets the password, on every later launch it asks for it. After the
 * configured number of wrong attempts the app exits. When the password is accepted, activities
 * of the app that ran while it was locked are recreated, so they load the decrypted data.
 */
public class B9CCryptoActivity extends Activity {

    /** Whether the launcher activity of the app is to be started once the app is unlocked. */
    static final String EXTRA_RELAUNCH = "app.black9cloud.extension.RELAUNCH";

    private static final int MIN_PASSWORD_LENGTH = 6;

    private SharedPreferences state;
    private boolean relaunch;
    private boolean firstLaunch;
    private int wrongAttempts;
    private int maxAttempts = 10;

    private EditText passwordInput;
    private EditText confirmInput;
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
            setResult(RESULT_OK, new Intent().putExtra(EXTRA_RELAUNCH, relaunch));
            finish();
            return;
        }

        buildUi();
    }

    private int readMaxAttempts() {
        java.util.Properties properties = B9CProps.read(this, "b9c_crypto.properties");
        return properties == null ? 10 : B9CProps.integer(properties, "maxWrongAttempts", 10);
    }

    private void buildUi() {
        float density = getResources().getDisplayMetrics().density;
        int padding = (int) (24 * density);

        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setGravity(Gravity.CENTER_HORIZONTAL);
        root.setPadding(padding, padding * 2, padding, padding);

        TextView title = new TextView(this);
        title.setText("BLACK 9 CLOUD");
        title.setTextColor(Color.BLACK);
        title.setTextSize(20f);
        title.setTypeface(title.getTypeface(), android.graphics.Typeface.BOLD);
        title.setAllCaps(true);
        title.setLetterSpacing(0.08f);
        title.setGravity(Gravity.CENTER);
        root.addView(title);

        TextView message = new TextView(this);
        message.setText(firstLaunch
                ? "Set a new password for this app"
                : "Enter the password to unlock this app");
        message.setTextColor(Color.DKGRAY);
        message.setTextSize(13f);
        message.setGravity(Gravity.CENTER);
        message.setPadding(0, (int) (16 * density), 0, (int) (24 * density));
        root.addView(message);

        passwordInput = new EditText(this);
        passwordInput.setHint("Password");
        passwordInput.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_VARIATION_PASSWORD);
        passwordInput.setSingleLine(true);
        root.addView(passwordInput, matchWidth());

        confirmInput = new EditText(this);
        confirmInput.setHint("Confirm password");
        confirmInput.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_VARIATION_PASSWORD);
        confirmInput.setSingleLine(true);
        confirmInput.setVisibility(firstLaunch ? View.VISIBLE : View.GONE);
        LinearLayout.LayoutParams confirmParams = matchWidth();
        confirmParams.topMargin = (int) (12 * density);
        root.addView(confirmInput, confirmParams);

        errorText = new TextView(this);
        errorText.setTextColor(Color.RED);
        errorText.setTextSize(12f);
        errorText.setVisibility(View.GONE);
        root.addView(errorText, matchWidth());

        LinearLayout buttons = new LinearLayout(this);
        buttons.setOrientation(LinearLayout.HORIZONTAL);
        buttons.setGravity(Gravity.END);

        Button exitButton = new Button(this);
        exitButton.setText("EXIT");
        exitButton.setOnClickListener(v -> finishAffinity());
        buttons.addView(exitButton);

        Button unlockButton = new Button(this);
        unlockButton.setText(firstLaunch ? "SET" : "UNLOCK");
        unlockButton.setOnClickListener(v -> onSubmit());
        buttons.addView(unlockButton);

        LinearLayout.LayoutParams buttonsParams = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        buttonsParams.topMargin = (int) (24 * density);
        root.addView(buttons, buttonsParams);

        setContentView(root, new ViewGroup.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
    }

    private LinearLayout.LayoutParams matchWidth() {
        return new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
    }

    private void onSubmit() {
        String password = passwordInput.getText().toString();

        if (password.length() < MIN_PASSWORD_LENGTH) {
            showError("The password must be at least " + MIN_PASSWORD_LENGTH + " characters.");
            return;
        }

        if (firstLaunch) {
            if (!password.equals(confirmInput.getText().toString())) {
                showError("The passwords do not match.");
                return;
            }
            setPassword(password);
            return;
        }

        if (verify(password)) {
            byte[] key = B9CCrypto.deriveOrNull(password.toCharArray(), currentSalt());
            if (key == null) {
                showError("This device cannot derive the encryption key.");
                return;
            }

            unlock(key);
            return;
        }

        wrongAttempts++;
        int remaining = maxAttempts - wrongAttempts;

        if (remaining <= 0) {
            new AlertDialog.Builder(this)
                    .setTitle("Too many attempts")
                    .setMessage("The data of this app is locked. Reinstall the app to reset it.")
                    .setCancelable(false)
                    .setPositiveButton("Exit", (dialog, which) -> finishAffinity())
                    .show();
            return;
        }

        passwordInput.setText("");
        showError("Wrong password. " + remaining + " attempts left.");
    }

    private void setPassword(String password) {
        byte[] salt = B9CCrypto.randomBytes(16);
        byte[] key = B9CCrypto.deriveOrNull(password.toCharArray(), salt);
        if (key == null) {
            showError("This device cannot derive the encryption key.");
            return;
        }

        byte[] verifier = B9CCrypto.sha256OrNull(key);
        if (verifier == null) {
            showError("This device cannot derive the encryption key.");
            return;
        }

        state.edit()
                .putString(B9CCrypto.KEY_SALT, B9CCrypto.encode(salt))
                .putString(B9CCrypto.KEY_VERIFIER, B9CCrypto.encode(verifier))
                .commit();

        Arrays.fill(key, (byte) 0);
        byte[] fresh = B9CCrypto.deriveOrNull(password.toCharArray(), salt);
        if (fresh == null) {
            showError("This device cannot derive the encryption key.");
            return;
        }

        unlock(fresh);
    }

    /**
     * Makes the key of the app available, and lets the app continue.
     */
    private void unlock(byte[] key) {
        B9CCrypto.unlock(key);
        Toast.makeText(this, "Unlocked", Toast.LENGTH_SHORT).show();

        // The launcher gate starts this screen for a result and opens the app itself.
        setResult(RESULT_OK, new Intent().putExtra(EXTRA_RELAUNCH, relaunch));

        if (!relaunch || startedByLauncherGate()) {
            B9CCrypto.onUnlocked(this, false);
        } else {
            B9CCrypto.onUnlocked(this, true);
        }

        finish();
    }

    private boolean startedByLauncherGate() {
        return getCallingActivity() != null;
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
        B9CCrypto.lockScreenDestroyed();
    }

    @Override
    protected void onResume() {
        super.onResume();

        // Two screens may have been started at once; the second one closes once one succeeded.
        if (B9CCrypto.isUnlocked()) {
            setResult(RESULT_OK, new Intent().putExtra(EXTRA_RELAUNCH, relaunch));
            finish();
        }
    }

    private boolean verify(String password) {
        byte[] salt = currentSalt();
        byte[] verifier = currentVerifier();
        if (salt == null || verifier == null) {
            return false;
        }

        byte[] key = B9CCrypto.deriveOrNull(password.toCharArray(), salt);
        if (key == null) {
            return false;
        }

        byte[] hash = B9CCrypto.sha256OrNull(key);
        Arrays.fill(key, (byte) 0);

        return hash != null && Arrays.equals(hash, verifier);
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
        errorText.setText(message);
        errorText.setVisibility(View.VISIBLE);
    }
}
