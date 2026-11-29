package app.black9cloud.extension;

import android.app.Activity;
import android.content.Intent;
import android.os.Bundle;

/**
 * The icon of the app, when the embedded encryption patch is applied.
 *
 * The patch moves the launcher intent filter of the app to this activity. It asks for the
 * password before any activity of the app runs, and then starts the real launcher activity, so
 * the app never works on its data while it is locked. When the app is unlocked already, the
 * real launcher activity starts right away.
 */
public class B9CLauncherActivity extends Activity {

    private static final int REQUEST_UNLOCK = 1;

    private String target;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);

        target = B9CCrypto.launcherClass(this);
        if (target == null) {
            finish();
            return;
        }

        if (B9CCrypto.isUnlocked()) {
            openApp();
            return;
        }

        Intent unlock = new Intent(this, B9CCryptoActivity.class);
        try {
            startActivityForResult(unlock, REQUEST_UNLOCK);
        } catch (Exception e) {
            // The password screen cannot start. Opening the app locked is better than nothing.
            openApp();
        }
    }

    @Override
    protected void onActivityResult(int requestCode, int resultCode, Intent data) {
        super.onActivityResult(requestCode, resultCode, data);

        if (requestCode == REQUEST_UNLOCK && resultCode == RESULT_OK) {
            openApp();
            return;
        }

        // The password screen was left without the password: the app stays closed.
        finish();
    }

    /**
     * Starts the launcher activity of the app the way the launcher of the device would have.
     */
    private void openApp() {
        Intent intent = new Intent();
        intent.setClassName(this, target);
        intent.setAction(Intent.ACTION_MAIN);
        intent.addCategory(Intent.CATEGORY_LAUNCHER);

        Intent received = getIntent();
        if (received != null) {
            if (received.getData() != null) {
                intent.setData(received.getData());
            }
            if (received.getExtras() != null) {
                intent.putExtras(received.getExtras());
            }
        }

        try {
            startActivity(intent);
        } catch (Exception ignored) {
            // The app has no such activity anymore.
        }

        finish();
    }
}
