package app.black9cloud.extension;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.Intent;
import android.graphics.Color;
import android.graphics.Typeface;
import android.net.Uri;
import android.os.Bundle;
import android.text.InputType;
import android.view.Gravity;
import android.view.ViewGroup;
import android.widget.Button;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;
import android.widget.Toast;

import java.io.InputStream;
import java.io.OutputStream;

/**
 * The BLACK 9 CLOUD settings of an app with the encrypted storage patch.
 *
 * Reached by long-pressing the icon of the app and choosing "BLACK 9 CLOUD", it exports the
 * data of the app as an encrypted {@code .b9c} archive, restores such an archive, or locks the
 * app. Nothing here works while the app is locked.
 *
 * The backup password can be the same as the password that unlocks the app, or a different
 * one. Whatever is used to export must be used to restore, and there is no way back without it.
 */
public class B9CSettingsActivity extends Activity {

    private static final int REQUEST_EXPORT = 1;
    private static final int REQUEST_RESTORE = 2;

    private static final String ARCHIVE_MIME = "application/octet-stream";

    private boolean restoring;
    private Uri pendingArchive;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        setContentView(new LinearLayout(this));
    }

    @Override
    protected void onResume() {
        super.onResume();

        if (!B9CCrypto.isUnlocked()) {
            // The data is encrypted with the password, so it cannot be exported while locked.
            buildLockedUi();
            return;
        }

        buildUi();
    }

    private void buildLockedUi() {
        float density = getResources().getDisplayMetrics().density;
        int padding = (int) (24 * density);

        LinearLayout content = new LinearLayout(this);
        content.setOrientation(LinearLayout.VERTICAL);
        content.setPadding(padding, padding * 2, padding, padding);

        TextView status = new TextView(this);
        status.setText("This app is locked. Enter the password to export or restore a backup.");
        status.setTextColor(Color.DKGRAY);
        status.setTextSize(14f);
        status.setPadding(0, 0, 0, (int) (24 * density));
        content.addView(status);

        content.addView(button("Unlock", v -> B9CCrypto.showLockScreen(this, false)));
        content.addView(button("Close", v -> finish()));

        setContentView(content, new ViewGroup.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.MATCH_PARENT));
    }

    private void buildUi() {
        float density = getResources().getDisplayMetrics().density;
        int padding = (int) (24 * density);

        LinearLayout content = new LinearLayout(this);
        content.setOrientation(LinearLayout.VERTICAL);
        content.setPadding(padding, padding * 2, padding, padding);

        TextView title = new TextView(this);
        title.setText("BLACK 9 CLOUD");
        title.setTextColor(Color.BLACK);
        title.setTextSize(20f);
        title.setTypeface(title.getTypeface(), Typeface.BOLD);
        title.setAllCaps(true);
        title.setLetterSpacing(0.08f);
        content.addView(title);

        TextView status = new TextView(this);
        status.setText("This app is unlocked. Its preferences and the files it stores with the "
                + "app file API are encrypted. Databases and files the app shares with other "
                + "apps are not.");
        status.setTextColor(Color.DKGRAY);
        status.setTextSize(13f);
        status.setPadding(0, (int) (12 * density), 0, (int) (24 * density));
        content.addView(status);

        content.addView(button("Export encrypted backup (.b9c)", v -> startPicker(false)));
        content.addView(button("Restore from a .b9c backup", v -> startPicker(true)));
        content.addView(button("Lock this app now", v -> confirmLock()));
        content.addView(button("Close", v -> finish()));

        ScrollView scroll = new ScrollView(this);
        scroll.addView(content);

        setContentView(scroll, new ViewGroup.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.MATCH_PARENT));
    }

    private Button button(String label, android.view.View.OnClickListener listener) {
        Button button = new Button(this);
        button.setText(label);
        button.setGravity(Gravity.START | Gravity.CENTER_VERTICAL);
        button.setAllCaps(false);
        button.setOnClickListener(listener);
        return button;
    }

    private void startPicker(boolean restore) {
        restoring = restore;
        pendingArchive = null;

        Intent intent = new Intent(restore ? Intent.ACTION_OPEN_DOCUMENT : Intent.ACTION_CREATE_DOCUMENT);
        intent.addCategory(Intent.CATEGORY_OPENABLE);
        intent.setType(ARCHIVE_MIME);

        if (!restore) {
            intent.putExtra(Intent.EXTRA_TITLE, getPackageName() + ".b9c");
        }

        try {
            startActivityForResult(intent, restore ? REQUEST_RESTORE : REQUEST_EXPORT);
        } catch (Exception e) {
            toast("This device has no file picker for backups");
        }
    }

    @Override
    protected void onActivityResult(int requestCode, int resultCode, Intent data) {
        super.onActivityResult(requestCode, resultCode, data);

        if (resultCode != RESULT_OK || data == null || data.getData() == null) {
            return;
        }

        pendingArchive = data.getData();
        restoring = requestCode == REQUEST_RESTORE;

        askBackupPassword();
    }

    /**
     * Asks for the password of the archive. It may be the same password that unlocks the app,
     * or a different one: whatever is used to export must be used to restore.
     */
    private void askBackupPassword() {
        Uri archive = pendingArchive;
        if (archive == null) {
            return;
        }

        EditText input = new EditText(this);
        input.setHint(restoring ? "Backup password" : "Backup password (the app's, or another)");
        input.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_VARIATION_PASSWORD);
        input.setSingleLine(true);

        new AlertDialog.Builder(this)
                .setTitle(restoring ? "Restore backup" : "Export backup")
                .setMessage(restoring
                        ? "Enter the password this backup was exported with. The preferences and "
                                + "files of the backup replace the current ones. Other files of "
                                + "the app stay."
                        : "The archive is encrypted with this password. Without it the backup "
                                + "cannot be restored. It can be the password of this app, or a "
                                + "separate one.")
                .setView(input)
                .setCancelable(false)
                .setNegativeButton("Cancel", null)
                .setPositiveButton(restoring ? "Restore" : "Export", (dialog, which) -> {
                    String password = input.getText().toString();
                    if (password.length() < 4) {
                        toast("The backup password must be at least 4 characters");
                        return;
                    }
                    runWithArchive(archive, password.toCharArray());
                })
                .show();
    }

    private void runWithArchive(Uri archive, char[] password) {
        if (restoring) {
            restore(archive, password);
        } else {
            export(archive, password);
        }
    }

    private void export(Uri archive, char[] password) {
        try (OutputStream out = getContentResolver().openOutputStream(archive)) {
            if (out == null) {
                toast("The backup file cannot be written");
                return;
            }
            B9CBackup.exportTo(this, out, password);
            toast("Encrypted backup exported");
        } catch (Exception e) {
            toast("The backup failed: " + e.getMessage());
        } finally {
            java.util.Arrays.fill(password, '\0');
        }
    }

    private void restore(Uri archive, char[] password) {
        try (InputStream in = getContentResolver().openInputStream(archive)) {
            if (in == null) {
                toast("The backup file cannot be read");
                return;
            }
            B9CBackup.restoreFrom(this, in, password);
            toast("Backup restored");
        } catch (Exception e) {
            toast("The restore failed: " + e.getMessage());
        } finally {
            java.util.Arrays.fill(password, '\0');
        }
    }

    private void confirmLock() {
        new AlertDialog.Builder(this)
                .setTitle("Lock this app")
                .setMessage("The app closes, the key is erased from memory, and the password is "
                        + "asked again when it starts.")
                .setNegativeButton("Cancel", null)
                .setPositiveButton("Lock", (dialog, which) -> lockNow())
                .show();
    }

    private void lockNow() {
        B9CCrypto.lock();
        B9CCrypto.showLockScreen(this, true);
        finishAffinity();
    }

    private void toast(String message) {
        Toast.makeText(this, message, Toast.LENGTH_LONG).show();
    }
}
