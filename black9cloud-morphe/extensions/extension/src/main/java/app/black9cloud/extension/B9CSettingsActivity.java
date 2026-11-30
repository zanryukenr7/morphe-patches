package app.black9cloud.extension;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.Context;
import android.content.Intent;
import android.graphics.Color;
import android.graphics.Typeface;
import android.net.Uri;
import android.os.Bundle;
import android.text.InputType;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.EditText;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;
import android.widget.Toast;

import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashSet;
import java.util.Set;

/**
 * The BLACK 9 CLOUD menu of an app with the encrypted storage patch: the encrypted backup, the
 * exports, the share options and the lock. Reached by long-pressing the icon of the app, or by
 * the dragon button the patch draws on top of the app, see {@link B9COverlay}. While the app is
 * locked, the password screen of {@link B9CLockScreen} covers it.
 *
 * Nothing here works while the app is locked, because the data is encrypted with the password.
 * The backup password can be the same as the password that unlocks the app, or a different one.
 * Whatever is used to export must be used to restore, and there is no way back without it.
 */
public class B9CSettingsActivity extends Activity {

    static final String EXTRA_ACTION = "app.black9cloud.extension.ACTION";

    static final int ACTION_MENU = 0;
    static final int ACTION_EXPORT = 1;
    static final int ACTION_SELECTIVE = 2;
    static final int ACTION_SHARE = 3;
    static final int ACTION_TEMPORARY = 4;
    static final int ACTION_MASS = 5;
    static final int ACTION_LOCK = 6;

    private static final int REQUEST_RESTORE = 1;
    private static final int REQUEST_SELECTIVE = 2;
    private static final int REQUEST_TEMPORARY = 3;
    private static final int REQUEST_EXPORT_FALLBACK = 4;
    private static final int REQUEST_MASS_FALLBACK = 5;

    private static final String ARCHIVE_MIME = "application/octet-stream";
    private static final String ZIP_MIME = "application/zip";

    /** What the picker is to do once it returns. */
    private TextView statusLine;
    private TextView statusDetail;
    private boolean restoring;
    private boolean fallbackPlain;
    private Uri pendingArchive;
    private char[] pendingPassword;
    private Set<String> pendingOnly;

    static void start(Context context, int action) {
        Intent intent = new Intent(context, B9CSettingsActivity.class);
        intent.putExtra(EXTRA_ACTION, action);
        intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
        try {
            context.startActivity(intent);
        } catch (Exception ignored) {
            // The app does not let the menu start.
        }
    }

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        getWindow().setStatusBarColor(Color.BLACK);
        getWindow().setNavigationBarColor(Color.BLACK);
        B9CShare.cleanup(this);

        if (!B9CCrypto.isUnlocked()) {
            buildLockedUi();
            // The password screen goes on top of the menu, as it does on top of the app.
            B9CLockScreen.attach(this);
            return;
        }

        int action = getIntent().getIntExtra(EXTRA_ACTION, ACTION_MENU);
        switch (action) {
            case ACTION_EXPORT:
                askBackupPassword(null);
                break;
            case ACTION_SELECTIVE:
                pickFiles(REQUEST_SELECTIVE, false);
                break;
            case ACTION_SHARE:
                exportToShare(null);
                break;
            case ACTION_TEMPORARY:
                pickFiles(REQUEST_TEMPORARY, true);
                break;
            case ACTION_MASS:
                askAppPassword();
                break;
            case ACTION_LOCK:
                lockNow();
                break;
            default:
                buildMenuUi();
        }
    }

    private void buildLockedUi() {
        LinearLayout content = column();
        content.addView(emblem(dp(60)));
        content.addView(heading("BLACK 9 CLOUD"));
        content.addView(text("LOCKED", 0xFFFF6B6B));
        content.addView(text("The data of this app is encrypted. Enter the password to export, share or lock it.", 0xFF8A8A8A));
        content.addView(button("UNLOCK", v -> B9CLockScreen.attach(this)));
        content.addView(button("CLOSE", v -> finish()));
        show(content);
    }

    private void buildMenuUi() {
        LinearLayout content = column();
        content.addView(emblem(dp(60)));
        content.addView(heading("BLACK 9 CLOUD"));
        content.addView(statusCard());
        content.addView(button("RUN ENCRYPTION TEST", v -> runSelfTest()));
        content.addView(button("ENCRYPTED BACKUP (.B9C)", v -> askBackupPassword(null)));
        content.addView(button("SELECTIVE EXPORT", v -> pickFiles(REQUEST_SELECTIVE, false)));
        content.addView(button("SHARE ENCRYPTED .B9C", v -> exportToShare(null)));
        content.addView(button("TEMPORARY PLAINTEXT SHARE (5 MIN)", v -> pickFiles(REQUEST_TEMPORARY, true)));
        content.addView(button("MASS PLAINTEXT EXPORT", v -> askAppPassword()));
        content.addView(button("RESTORE FROM .B9C", v -> startRestorePicker()));
        content.addView(button(B9COverlay.isHidden(this) ? "SHOW DRAGON BUTTON" : "HIDE DRAGON BUTTON",
                v -> toggleDragon()));
        content.addView(button("LOCK STORAGE NOW", v -> lockNow()));
        TextView wipe = button("FULL APP WIPE · IRREVERSIBLE", v -> confirmFullWipe());
        wipe.setTextColor(0xFFFF6B6B);
        content.addView(wipe);
        content.addView(text("Requires the master password. Attempts a random overwrite and deletes " +
                "this app's private data only. Flash storage may retain old physical blocks; " +
                "secure erasure cannot be guaranteed.", 0xFF777777));
        content.addView(button("CLOSE", v -> finish()));
        show(content);
    }

    /** Requires the master password immediately before the irreversible app-data wipe. */
    private void confirmFullWipe() {
        EditText password = new EditText(this);
        password.setHint("Master password");
        password.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_VARIATION_PASSWORD);
        password.setSingleLine(true);

        LinearLayout prompt = new LinearLayout(this);
        prompt.setOrientation(LinearLayout.VERTICAL);
        prompt.setPadding(dp(24), dp(4), dp(24), dp(8));
        TextView warning = text("This attempts to overwrite and delete this app's private files, " +
                "its own external files, preferences, databases and caches. The app will reset and ask you to set a new " +
                "password when next opened. It cannot erase other apps or guarantee removal from " +
                "flash-storage backups and remapped blocks.", 0xFFD0D0D0);
        warning.setPadding(0, 0, 0, dp(12));
        prompt.addView(warning);
        prompt.addView(password);

        new AlertDialog.Builder(this)
                .setTitle("Full app wipe")
                .setView(prompt)
                .setNegativeButton("CANCEL", null)
                .setPositiveButton("VERIFY AND WIPE", (dialog, which) -> {
                    char[] entered = password.getText().toString().toCharArray();
                    password.setText("");
                    toast("Verifying password…");
                    new Thread(() -> {
                        boolean valid = B9CCrypto.verifyMasterPassword(this, entered);
                        runOnUiThread(() -> {
                            if (!valid) {
                                new AlertDialog.Builder(this)
                                        .setTitle("Wipe cancelled")
                                        .setMessage("The master password did not match. No files were wiped.")
                                        .setPositiveButton("OK", null)
                                        .show();
                                return;
                            }
                            runAppWipe();
                        });
                    }, "b9c-wipe-verify").start();
                })
                .show();
    }

    /** Overwrites and deletes only the private data directory of this patched app. */
    private void runAppWipe() {
        toast("Overwriting this app's files. Keep the app open…");
        new Thread(() -> {
            String result = B9CCrypto.overwriteAndDeleteAppData(this);
            runOnUiThread(() -> new AlertDialog.Builder(this)
                    .setTitle("Wipe result")
                    .setMessage(result)
                    .setCancelable(false)
                    .setPositiveButton("CLOSE APP", (dialog, which) -> {
                        B9CCrypto.lock();
                        android.os.Process.killProcess(android.os.Process.myPid());
                    })
                    .show());
        }, "b9c-app-wipe").start();
    }

    // region Exports

    /**
     * Asks for the password of the archive. It may be the same password that unlocks the app,
     * or a different one: whatever is used to export must be used to restore.
     */
    private void askBackupPassword(Set<String> only) {
        EditText input = new EditText(this);
        input.setHint("Backup password (this app's, or another)");
        input.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_VARIATION_PASSWORD);
        input.setSingleLine(true);
        new AlertDialog.Builder(this)
                .setTitle("Export encrypted backup")
                .setMessage("The archive is encrypted with this password. Without it the backup "
                        + "cannot be restored. It can be the password of this app, or a separate one. "
                        + "The file is saved as " + archiveName(only) + " in the Downloads folder.")
                .setView(input)
                .setCancelable(true)
                .setNegativeButton("Cancel", (dialog, which) -> finishIfAction())
                .setPositiveButton("Export", (dialog, which) -> {
                    String password = input.getText().toString();
                    if (password.length() < 4) {
                        toast("The backup password must be at least 4 characters");
                        finishIfAction();
                        return;
                    }
                    exportToDownloads(password.toCharArray(), only);
                })
                .show();
    }

    /** The name of the archive: the package name of the app, so every app's backup is distinct. */
    private String archiveName(Set<String> only) {
        return getPackageName() + (only == null ? "" : "-selective") + ".b9c";
    }

    private void exportToDownloads(char[] password, Set<String> only) {
        String name = archiveName(only);
        toast("Exporting " + name + "…");
        new Thread(() -> {
            String result;
            try {
                boolean written = B9CShare.writeToDownloads(this, name, ARCHIVE_MIME,
                        out -> B9CBackup.exportTo(this, out, password, only));
                result = written ? null : "picker";
            } catch (Exception e) {
                result = "The backup failed: " + e.getMessage();
            }
            String message = result;
            runOnUiThread(() -> {
                if (message == null) {
                    toast("Saved: Downloads/BLACK 9 CLOUD/" + name);
                    Arrays.fill(password, '\0');
                    finishIfAction();
                } else if ("picker".equals(message)) {
                    pendingPassword = password;
                    pendingOnly = only;
                    fallbackPlain = false;
                    startExportPicker(name);
                } else {
                    toast(message);
                    finishIfAction();
                }
            });
        }, "b9c-export").start();
    }

    /** For devices before Android 10: the system file picker, with the name filled in. */
    private void startExportPicker(String name) {
        Intent intent = new Intent(Intent.ACTION_CREATE_DOCUMENT);
        intent.addCategory(Intent.CATEGORY_OPENABLE);
        intent.setType(fallbackPlain ? ZIP_MIME : ARCHIVE_MIME);
        intent.putExtra(Intent.EXTRA_TITLE, name);
        try {
            startActivityForResult(intent, fallbackPlain ? REQUEST_MASS_FALLBACK : REQUEST_EXPORT_FALLBACK);
        } catch (Exception e) {
            toast("This device has no file picker for backups");
            pendingPassword = null;
            finishIfAction();
        }
    }

    private void exportToShare(Set<String> only) {
        askSharePassword(only);
    }

    private void askSharePassword(Set<String> only) {
        EditText input = new EditText(this);
        input.setHint("Password of the shared archive");
        input.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_VARIATION_PASSWORD);
        input.setSingleLine(true);
        new AlertDialog.Builder(this)
                .setTitle("Share encrypted .b9c")
                .setMessage("The archive is encrypted with this password. The receiver needs it to "
                        + "restore the archive with a BLACK 9 CLOUD patched app.")
                .setView(input)
                .setCancelable(true)
                .setNegativeButton("Cancel", (dialog, which) -> finishIfAction())
                .setPositiveButton("Share", (dialog, which) -> {
                    String password = input.getText().toString();
                    if (password.length() < 4) {
                        toast("The backup password must be at least 4 characters");
                        finishIfAction();
                        return;
                    }
                    shareArchive(password.toCharArray(), only);
                })
                .show();
    }

    private void shareArchive(char[] password, Set<String> only) {
        new Thread(() -> {
            File file;
            try {
                file = B9CShare.newShareFile(this, archiveName(only));
                try (OutputStream out = new FileOutputStream(file)) {
                    B9CBackup.exportTo(this, out, password, only);
                }
                B9CShare.expire(file, B9CShare.BACKUP_MILLIS);
            } catch (Exception e) {
                runOnUiThread(() -> {
                    toast("The share failed: " + e.getMessage());
                    finishIfAction();
                });
                return;
            }
            Arrays.fill(password, '\0');
            File shared = file;
            runOnUiThread(() -> B9CShare.share(this, shared, ARCHIVE_MIME, "Share encrypted backup"));
        }, "b9c-share").start();
    }

    /** Decrypts one file into the share directory and hands it to another app for 5 minutes. */
    private void temporaryShare(String relativePath) {
        new Thread(() -> {
            File source = new File(getFilesDir(), relativePath);
            String name = source.getName();
            File target;
            try {
                target = B9CShare.newShareFile(this, name);
                try (InputStream in = B9CCrypto.openFileStream(source);
                     OutputStream out = new FileOutputStream(target)) {
                    byte[] buffer = new byte[64 * 1024];
                    int read;
                    while ((read = in.read(buffer)) >= 0) {
                        out.write(buffer, 0, read);
                    }
                }
                B9CShare.expire(target, B9CShare.TEMPORARY_MILLIS);
            } catch (Exception e) {
                runOnUiThread(() -> {
                    toast("The file cannot be shared: " + e.getMessage());
                    finishIfAction();
                });
                return;
            }
            File shared = target;
            runOnUiThread(() -> {
                toast("Plain copy deleted in 5 minutes");
                B9CShare.share(this, shared, "application/octet-stream", "Share " + name + " (5 minutes)");
            });
        }, "b9c-temp").start();
    }

    /** The mass export of everything in plain text, only after the password is entered again. */
    private void askAppPassword() {
        EditText input = new EditText(this);
        input.setHint("Master password");
        input.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_VARIATION_PASSWORD);
        input.setSingleLine(true);
        new AlertDialog.Builder(this)
                .setTitle("Export everything in plain text")
                .setMessage("Every preference and file of this app is written unencrypted to "
                        + getPackageName() + "-plaintext.zip in the Downloads folder. "
                        + "Enter the master password to confirm.")
                .setView(input)
                .setCancelable(true)
                .setNegativeButton("Cancel", (dialog, which) -> finishIfAction())
                .setPositiveButton("Export", (dialog, which) -> massExport(input.getText().toString()))
                .show();
    }

    private void massExport(String password) {
        char[] characters = password.toCharArray();
        new Thread(() -> {
            boolean accepted;
            byte[] key = null;
            try {
                String saltValue = B9CCrypto.state(this).getString(B9CCrypto.KEY_SALT, null);
                String verifierValue = B9CCrypto.state(this).getString(B9CCrypto.KEY_VERIFIER, null);
                if (saltValue != null && verifierValue != null) {
                    key = B9CCrypto.deriveOrNull(characters, B9CCrypto.decode(saltValue));
                    byte[] hash = key == null ? null : B9CCrypto.sha256OrNull(key);
                    accepted = hash != null && Arrays.equals(hash, B9CCrypto.decode(verifierValue));
                } else {
                    accepted = false;
                }
            } catch (Exception e) {
                accepted = false;
            }
            Arrays.fill(characters, '\0');
            if (key != null) {
                Arrays.fill(key, (byte) 0);
            }
            boolean ok = accepted;
            runOnUiThread(() -> {
                if (!ok) {
                    toast("Wrong password");
                    finishIfAction();
                    return;
                }
                exportPlainZip();
            });
        }, "b9c-verify").start();
    }

    private void exportPlainZip() {
        pendingOnly = null;
        String name = getPackageName() + "-plaintext.zip";
        toast("Exporting " + name + "…");
        new Thread(() -> {
            String result;
            try {
                boolean written = B9CShare.writeToDownloads(this, name, ZIP_MIME,
                        out -> B9CBackup.exportPlaintextZip(this, out));
                result = written ? null : "picker";
            } catch (Exception e) {
                result = "The export failed: " + e.getMessage();
            }
            String message = result;
            runOnUiThread(() -> {
                if (message == null) {
                    toast("Saved: Downloads/BLACK 9 CLOUD/" + name);
                    finishIfAction();
                } else if ("picker".equals(message)) {
                    fallbackPlain = true;
                    startExportPicker(name);
                } else {
                    toast(message);
                    finishIfAction();
                }
            });
        }, "b9c-plain").start();
    }

    private void pickFiles(int request, boolean single) {
        Intent intent = new Intent(this, B9CFilePickerActivity.class);
        intent.putExtra(B9CFilePickerActivity.EXTRA_SINGLE, single);
        startActivityForResult(intent, request);
    }

    private void startRestorePicker() {
        Intent intent = new Intent(Intent.ACTION_OPEN_DOCUMENT);
        intent.addCategory(Intent.CATEGORY_OPENABLE);
        intent.setType(ARCHIVE_MIME);
        try {
            startActivityForResult(intent, REQUEST_RESTORE);
        } catch (Exception e) {
            toast("This device has no file picker for backups");
        }
    }

    private void lockNow() {
        B9CCrypto.lockNow(this);
        finish();
    }

    /** Hides or shows the dragon button of the overlay, which lasts until it is changed again. */
    private void toggleDragon() {
        boolean hidden = !B9COverlay.isHidden(this);
        B9COverlay.setHidden(this, hidden);
        toast(hidden ? "The dragon button is hidden" : "The dragon button is shown");
        recreate();
    }

    /** An action started from the dragon button closes this screen once it is done. */
    private void finishIfAction() {
        if (getIntent().getIntExtra(EXTRA_ACTION, ACTION_MENU) != ACTION_MENU) {
            finish();
        }
    }

    @Override
    protected void onActivityResult(int requestCode, int resultCode, Intent data) {
        super.onActivityResult(requestCode, resultCode, data);

        if (requestCode == REQUEST_SELECTIVE && resultCode == RESULT_OK && data != null) {
            ArrayList<String> files = data.getStringArrayListExtra(B9CFilePickerActivity.EXTRA_FILES);
            if (files != null && !files.isEmpty()) {
                askBackupPassword(new HashSet<>(files));
                return;
            }
            finishIfAction();
            return;
        }

        if (requestCode == REQUEST_TEMPORARY && resultCode == RESULT_OK && data != null) {
            String file = data.getStringExtra(B9CFilePickerActivity.EXTRA_FILE);
            if (file != null) {
                temporaryShare(file);
                return;
            }
            finishIfAction();
            return;
        }

        if (resultCode != RESULT_OK || data == null || data.getData() == null) {
            if (requestCode != REQUEST_RESTORE) {
                pendingPassword = null;
                finishIfAction();
            }
            return;
        }

        Uri uri = data.getData();
        if (requestCode == REQUEST_RESTORE) {
            pendingArchive = uri;
            restoring = true;
            askRestorePassword();
        } else if (requestCode == REQUEST_EXPORT_FALLBACK || requestCode == REQUEST_MASS_FALLBACK) {
            writeTo(uri);
        }
    }

    private void askRestorePassword() {
        Uri archive = pendingArchive;
        if (archive == null) {
            return;
        }
        EditText input = new EditText(this);
        input.setHint("Backup password");
        input.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_VARIATION_PASSWORD);
        input.setSingleLine(true);
        new AlertDialog.Builder(this)
                .setTitle("Restore backup")
                .setMessage("Enter the password this backup was exported with. The preferences and "
                        + "files of the backup replace the current ones.")
                .setView(input)
                .setCancelable(true)
                .setNegativeButton("Cancel", null)
                .setPositiveButton("Restore", (dialog, which) -> {
                    String password = input.getText().toString();
                    restore(archive, password.toCharArray());
                })
                .show();
    }

    private void restore(Uri archive, char[] password) {
        new Thread(() -> {
            String result;
            try (InputStream in = getContentResolver().openInputStream(archive)) {
                if (in == null) {
                    result = "The backup file cannot be read";
                } else {
                    B9CBackup.restoreFrom(this, in, password);
                    result = null;
                }
            } catch (Exception e) {
                result = "The restore failed: " + e.getMessage();
            } finally {
                Arrays.fill(password, '\0');
            }
            String message = result;
            runOnUiThread(() -> toast(message == null ? "Backup restored" : message));
        }, "b9c-restore").start();
    }

    private void writeTo(Uri uri) {
        char[] password = pendingPassword;
        boolean plain = fallbackPlain;
        pendingPassword = null;
        new Thread(() -> {
            String result;
            try (OutputStream out = getContentResolver().openOutputStream(uri)) {
                if (out == null) {
                    result = "The file cannot be written";
                } else if (plain) {
                    B9CBackup.exportPlaintextZip(this, out);
                    result = null;
                } else if (password == null) {
                    result = "The backup password was lost";
                } else {
                    B9CBackup.exportTo(this, out, password, pendingOnly);
                    result = null;
                }
            } catch (Exception e) {
                result = "The export failed: " + e.getMessage();
            } finally {
                if (password != null) {
                    Arrays.fill(password, '\0');
                }
            }
            String message = result;
            runOnUiThread(() -> {
                toast(message == null ? "Exported" : message);
                finishIfAction();
            });
        }, "b9c-write").start();
    }

    // endregion

    // region Status

    /**
     * What the storage of this app looks like right now: whether the key is in memory, and how
     * many of its files carry the marker of an encrypted file.
     */
    private LinearLayout statusCard() {
        LinearLayout card = new LinearLayout(this);
        card.setOrientation(LinearLayout.VERTICAL);
        card.setPadding(dp(16), dp(14), dp(16), dp(14));

        android.graphics.drawable.GradientDrawable box = new android.graphics.drawable.GradientDrawable();
        box.setCornerRadius(dp(3));
        box.setColor(0xFF101214);
        box.setStroke(Math.max(1, dp(1)), 0xFF26292E);
        card.setBackground(box);

        statusLine = text("CHECKING THE STORAGE\u2026", 0xFF9A9A9A);
        statusLine.setTextSize(14f);
        statusLine.setLetterSpacing(0.2f);
        statusLine.setPadding(0, 0, 0, dp(4));
        card.addView(statusLine);

        statusDetail = text("", 0xFF8A8A8A);
        statusDetail.setTextSize(12f);
        statusDetail.setPadding(0, 0, 0, 0);
        card.addView(statusDetail);

        LinearLayout.LayoutParams params = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        params.bottomMargin = dp(4);
        card.setLayoutParams(params);

        scanStorage();
        return card;
    }

    /** Counts the files of the app that are stored encrypted, off the main thread. */
    private void scanStorage() {
        new Thread(() -> {
            int[] counts = new int[2];
            File root = getFilesDir();
            if (root != null) {
                countEncrypted(root, counts, 0);
            }
            int found = counts[0];
            int total = counts[0] + counts[1];
            runOnUiThread(() -> {
                if (statusLine == null || isFinishing()) {
                    return;
                }
                statusLine.setTextColor(found > 0 ? 0xFF6BE59A : 0xFFFF6B6B);
                statusLine.setText(B9CCrypto.isUnlocked()
                        ? (found > 0 ? "ENCRYPTED \u00b7 UNLOCKED" : "NOT ENCRYPTED YET \u00b7 UNLOCKED")
                        : "LOCKED");
                String detail = total == 0
                        ? "No files in the private storage of this app yet. Write something in the app, or run the encryption test."
                        : found + " of " + total + " files are stored AES-256-GCM encrypted.";
                if (B9CCrypto.hasNativeGeckoProfile(B9CSettingsActivity.this)) {
                    detail += " Gecko browser profile files are intentionally left untouched: native storage and SQLite are outside these hooks. This avoids corrupting browser data, but does not encrypt its history or profile.";
                }
                if (B9CCrypto.hasNativeTermuxStorage(B9CSettingsActivity.this)) {
                    detail += " Termux's files/usr, files/usr-staging and files/home are intentionally left untouched because native shell processes manage them. This avoids corrupting Termux, but these paths are not encrypted by this patch.";
                }
                statusDetail.setText(detail);
            });
        }, "b9c-scan").start();
    }

    /** @param counts Encrypted files at index 0, files stored as they are at index 1. */
    private static void countEncrypted(File directory, int[] counts, int depth) {
        if (depth > 10 || counts[0] + counts[1] >= 5000) {
            return;
        }
        File[] entries = directory.listFiles();
        if (entries == null) {
            return;
        }
        for (File entry : entries) {
            if (entry.isDirectory()) {
                countEncrypted(entry, counts, depth + 1);
            } else if (entry.isFile()) {
                if (B9CCrypto.isEncryptedFile(entry)) {
                    counts[0]++;
                } else {
                    counts[1]++;
                }
            }
        }
    }

    /**
     * Proves that the encryption works: writes a file through the same call the app's own calls
     * are rewritten to, looks at the bytes on disk, and reads the file back the way the app does.
     */
    private void runSelfTest() {
        toast("Running the encryption test\u2026");
        new Thread(() -> {
            String title;
            String message;
            String name = "b9cprobe-" + System.currentTimeMillis() + ".txt";
            File raw = new File(getFilesDir(), name);
            try {
                String expected = "BLACK 9 CLOUD probe " + System.nanoTime();
                try (FileOutputStream out = B9CCrypto.openFileOutput(this, name, Context.MODE_PRIVATE)) {
                    out.write(expected.getBytes("UTF-8"));
                }

                byte[] head = new byte[4];
                int read;
                try (FileInputStream in = new FileInputStream(raw)) {
                    read = in.read(head);
                }
                boolean marked = read == 4 && head[0] == 'B' && head[1] == '9'
                        && head[2] == 'C' && head[3] == 'F';

                String actual;
                try (FileInputStream in = B9CCrypto.openFileInput(this, name)) {
                    actual = new String(readAll(in), "UTF-8");
                }

                if (marked && expected.equals(actual)) {
                    title = "Encryption is working";
                    message = "The test file is stored encrypted on disk: it starts with the B9CF "
                            + "marker and its content is AES-256-GCM ciphertext, unreadable without "
                            + "the password. Reading it back through the file API of the app returned "
                            + "the original text, so the app sees its data normally.\n\n"
                            + "Nothing else to do here.";
                } else if (!marked) {
                    title = "Stored in plain text";
                    message = "The test file reached the disk without the B9CF marker, so it is not "
                            + "encrypted. Turn on \"Encrypt Internal Files\" and \"Encrypt Java File "
                            + "Streams\" in the options of the patch, then patch the app again.";
                } else {
                    title = "Encrypted, but it does not read back";
                    message = "The file is stored encrypted, but reading it back returned something "
                            + "else than what was written. Tell BLACK 9 CLOUD about this app.";
                }
            } catch (Exception e) {
                title = "The test could not run";
                message = String.valueOf(e.getMessage());
            } finally {
                raw.delete();
            }

            String resultTitle = title;
            String resultMessage = message;
            runOnUiThread(() -> new AlertDialog.Builder(this)
                    .setTitle(resultTitle)
                    .setMessage(resultMessage)
                    .setPositiveButton("OK", null)
                    .show());
        }, "b9c-selftest").start();
    }

    private static byte[] readAll(InputStream in) throws IOException {
        java.io.ByteArrayOutputStream out = new java.io.ByteArrayOutputStream();
        byte[] buffer = new byte[16 * 1024];
        int read;
        while ((read = in.read(buffer)) >= 0) {
            out.write(buffer, 0, read);
        }
        return out.toByteArray();
    }

    // endregion

    // region Views

    private LinearLayout column() {
        LinearLayout content = new LinearLayout(this);
        content.setOrientation(LinearLayout.VERTICAL);
        content.setGravity(Gravity.CENTER_HORIZONTAL);
        content.setPadding(dp(24), dp(32), dp(24), dp(24));
        return content;
    }

    private void show(LinearLayout content) {
        ScrollView scroll = new ScrollView(this);
        scroll.setBackgroundColor(Color.BLACK);
        scroll.addView(content);
        setContentView(scroll, new ViewGroup.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
    }

    private ImageView emblem(int size) {
        ImageView view = new ImageView(this);
        if (!B9CEmblem.showOn(view, "b9c_dragon_outline", "b9c_emblem", true)) {
            view.setVisibility(View.GONE);
        }
        view.setAdjustViewBounds(true);
        view.setLayoutParams(new LinearLayout.LayoutParams(size, size));
        return view;
    }

    private TextView heading(String text) {
        TextView view = new TextView(this);
        view.setText(text);
        view.setTextColor(0xFF9A9A9A);
        view.setTextSize(10f);
        view.setTypeface(Typeface.create("sans-serif-light", Typeface.NORMAL));
        view.setLetterSpacing(0.5f);
        view.setGravity(Gravity.CENTER);
        LinearLayout.LayoutParams params = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        params.topMargin = dp(24);
        params.bottomMargin = dp(24);
        view.setLayoutParams(params);
        return view;
    }

    private TextView text(String value, int color) {
        TextView view = new TextView(this);
        view.setText(value);
        view.setTextColor(color);
        view.setTextSize(12f);
        view.setTypeface(Typeface.create("sans-serif-light", Typeface.NORMAL));
        view.setLetterSpacing(0.06f);
        view.setPadding(0, 0, 0, dp(24));
        return view;
    }

    private TextView button(String label, View.OnClickListener listener) {
        TextView view = new TextView(this);
        view.setText(label);
        view.setTextColor(Color.WHITE);
        view.setTextSize(14f);
        view.setTypeface(Typeface.create("sans-serif-light", Typeface.NORMAL));
        view.setLetterSpacing(0.18f);
        view.setAllCaps(true);
        view.setGravity(Gravity.START | Gravity.CENTER_VERTICAL);
        view.setPadding(dp(4), dp(12), dp(4), dp(12));
        view.setClickable(true);
        view.setFocusable(true);
        view.setOnClickListener(listener);
        view.setOnTouchListener((v, event) -> {
            v.setAlpha(event.getAction() == android.view.MotionEvent.ACTION_DOWN ? 0.6f : 1f);
            return false;
        });
        return view;
    }

    private void toast(String message) {
        Toast.makeText(this, message, Toast.LENGTH_LONG).show();
    }

    private int dp(int value) {
        return Math.round(value * getResources().getDisplayMetrics().density);
    }

    // endregion
}
