package app.black9cloud.extension;

import android.app.Activity;
import android.graphics.Color;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.view.Gravity;
import android.view.ViewGroup;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.TextView;

/**
 * The BLACK 9 CLOUD intro screen: the emblem, the name and the tagline, shown for the
 * configured duration. The layout is built in code, so the app needs no layout resource.
 */
public class B9CIntroActivity extends Activity {

    static final String EXTRA_DURATION_MS = "b9c_intro_duration";
    static final String EXTRA_SHOW_TAGLINE = "b9c_intro_tagline";
    static final String EXTRA_BACKGROUND_COLOR = "b9c_intro_background";

    private static final String BLACK_BACKGROUND = "#000000";

    private final Handler handler = new Handler(Looper.getMainLooper());

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);

        long duration = Math.max(500L, Math.min(5000L, getIntent().getLongExtra(EXTRA_DURATION_MS, 1500L)));
        boolean showTagline = getIntent().getBooleanExtra(EXTRA_SHOW_TAGLINE, true);
        String backgroundColor = getIntent().getStringExtra(EXTRA_BACKGROUND_COLOR);
        if (backgroundColor == null || backgroundColor.isEmpty()) {
            backgroundColor = "#FFFFFF";
        }

        boolean isBlack = BLACK_BACKGROUND.equalsIgnoreCase(backgroundColor);

        float density = getResources().getDisplayMetrics().density;
        int padding = (int) (24 * density);

        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setGravity(Gravity.CENTER);
        root.setPadding(padding, padding * 2, padding, padding);
        try {
            root.setBackgroundColor(Color.parseColor(backgroundColor));
        } catch (IllegalArgumentException e) {
            root.setBackgroundColor(Color.WHITE);
            isBlack = false;
        }

        // The emblem drawable is copied into the app by the patch. If it is missing,
        // the text alone shows.
        int emblemId = 0;
        try {
            emblemId = getResources().getIdentifier("b9c_emblem", "drawable", getPackageName());
        } catch (Exception ignored) {
            // Without the emblem the text alone shows.
        }
        if (emblemId != 0) {
            try {
                ImageView emblem = new ImageView(this);
                emblem.setImageResource(emblemId);
                emblem.setAdjustViewBounds(true);
                int size = (int) (180 * density);
                emblem.setLayoutParams(new LinearLayout.LayoutParams(size, size));
                root.addView(emblem);
            } catch (Exception ignored) {
                // A broken emblem must not crash the intro.
            }
        }

        TextView title = new TextView(this);
        title.setText("BLACK 9 CLOUD");
        title.setTextColor(isBlack ? Color.WHITE : Color.BLACK);
        title.setTextSize(26f);
        title.setTypeface(title.getTypeface(), android.graphics.Typeface.BOLD);
        title.setAllCaps(true);
        title.setLetterSpacing(0.08f);
        title.setGravity(Gravity.CENTER);
        title.setPadding(0, (int) (18 * density), 0, 0);
        root.addView(title);

        TextView tagline = new TextView(this);
        tagline.setText("STEALTHY \u2022 CRUEL");
        tagline.setTextColor(isBlack ? Color.LTGRAY : Color.DKGRAY);
        tagline.setTextSize(11f);
        tagline.setTypeface(tagline.getTypeface(), android.graphics.Typeface.BOLD);
        tagline.setAllCaps(true);
        tagline.setLetterSpacing(0.35f);
        tagline.setGravity(Gravity.CENTER);
        tagline.setPadding(0, (int) (10 * density), 0, 0);
        tagline.setVisibility(showTagline ? ViewGroup.VISIBLE : ViewGroup.GONE);
        root.addView(tagline);

        setContentView(root, new ViewGroup.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.MATCH_PARENT));

        handler.postDelayed(this::finish, duration);
    }

    @Override
    protected void onDestroy() {
        handler.removeCallbacksAndMessages(null);
        super.onDestroy();
    }
}
