package app.black9cloud.extension;

import android.app.Activity;
import android.content.Intent;
import android.graphics.Color;
import android.graphics.Typeface;
import android.os.Bundle;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.ArrayAdapter;
import android.widget.Button;
import android.widget.LinearLayout;
import android.widget.ListView;
import android.widget.TextView;

import java.io.File;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

/**
 * Lists the files of the private directory of the app, decrypted names included, so the user
 * picks the ones to export or to share.
 */
public class B9CFilePickerActivity extends Activity {

    static final String EXTRA_SINGLE = "app.black9cloud.extension.SINGLE";
    static final String EXTRA_FILES = "app.black9cloud.extension.FILES";
    static final String EXTRA_FILE = "app.black9cloud.extension.FILE";

    private static final int MAX_FILES = 5000;

    private ListView list;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        getWindow().setStatusBarColor(Color.BLACK);
        getWindow().setNavigationBarColor(Color.BLACK);

        boolean single = getIntent().getBooleanExtra(EXTRA_SINGLE, false);

        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setBackgroundColor(Color.BLACK);
        root.setPadding(dp(24), dp(32), dp(24), dp(24));

        TextView title = new TextView(this);
        title.setText(single ? "SELECT A FILE" : "SELECT FILES TO EXPORT");
        title.setTextColor(Color.WHITE);
        title.setTextSize(12f);
        title.setTypeface(Typeface.create("sans-serif-light", Typeface.NORMAL));
        title.setLetterSpacing(0.3f);
        title.setPadding(0, 0, 0, dp(16));
        root.addView(title);

        List<String> files = new ArrayList<>();
        File directory = getFilesDir();
        if (directory != null) {
            collect(directory, "", files, 0);
        }
        Collections.sort(files);

        if (files.isEmpty()) {
            TextView empty = new TextView(this);
            empty.setText("No files in the private storage of this app.");
            empty.setTextColor(0xFF8A8A8A);
            empty.setTextSize(13f);
            root.addView(empty);
        } else {
            list = new ListView(this);
            list.setChoiceMode(single ? ListView.CHOICE_MODE_SINGLE : ListView.CHOICE_MODE_MULTIPLE);
            list.setAdapter(new ArrayAdapter<>(this,
                    single ? android.R.layout.simple_list_item_single_choice
                            : android.R.layout.simple_list_item_multiple_choice, files));
            root.addView(list, new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f));
        }

        LinearLayout buttons = new LinearLayout(this);
        buttons.setOrientation(LinearLayout.HORIZONTAL);
        buttons.setGravity(Gravity.END);
        buttons.addView(action("CANCEL", v -> finish()));
        Button export = action(single ? "SHARE" : "EXPORT", v -> export(single));
        export.setEnabled(!files.isEmpty());
        buttons.addView(export);
        root.addView(buttons);

        setContentView(root);
    }

    private void collect(File directory, String prefix, List<String> files, int depth) {
        if (depth > 12 || files.size() >= MAX_FILES) {
            return;
        }
        File[] entries = directory.listFiles();
        if (entries == null) {
            return;
        }
        for (File entry : entries) {
            String name = prefix.isEmpty() ? entry.getName() : prefix + "/" + entry.getName();
            if (entry.isDirectory()) {
                collect(entry, name, files, depth + 1);
            } else if (entry.isFile() && !entry.getName().startsWith("b9c-") && !name.endsWith(".b9c-tmp")) {
                files.add(name);
            }
        }
    }

    private Button action(String label, View.OnClickListener listener) {
        Button button = new Button(this);
        button.setText(label);
        button.setAllCaps(true);
        button.setOnClickListener(listener);
        return button;
    }

    private void export(boolean single) {
        if (list == null) {
            return;
        }
        Intent result = new Intent();
        if (single) {
            int position = list.getCheckedItemPosition();
            if (position < 0) {
                return;
            }
            result.putExtra(EXTRA_FILE, String.valueOf(list.getItemAtPosition(position)));
        } else {
            ArrayList<String> selected = new ArrayList<>();
            for (int i = 0; i < list.getCount(); i++) {
                if (list.isItemChecked(i)) {
                    selected.add(String.valueOf(list.getItemAtPosition(i)));
                }
            }
            if (selected.isEmpty()) {
                return;
            }
            result.putStringArrayListExtra(EXTRA_FILES, selected);
        }
        setResult(RESULT_OK, result);
        finish();
    }

    private int dp(int value) {
        return Math.round(value * getResources().getDisplayMetrics().density);
    }
}
