package app.black9cloud.extension;

import android.app.Activity;
import android.content.Context;
import android.content.SharedPreferences;
import android.graphics.Color;
import android.graphics.drawable.GradientDrawable;
import android.view.GestureDetector;
import android.view.Gravity;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewGroup;
import android.widget.FrameLayout;
import android.widget.ImageView;

import java.lang.ref.WeakReference;

/**
 * The dragon button the encrypted storage patch draws on top of the app: a small, translucent
 * emblem that sits at an edge of the screen and opens the BLACK 9 CLOUD menu.
 *
 * <ul>
 *   <li>It can be dragged anywhere; it snaps to the nearest left or right edge when let go.</li>
 *   <li>It is half transparent and turns opaque while it is touched.</li>
 *   <li>A tap opens the menu, a double tap locks the app now.</li>
 *   <li>It can be hidden from the menu, and stays hidden until it is shown again.</li>
 * </ul>
 *
 * The button is only drawn while the app is unlocked: while it is locked, the password screen
 * covers everything.
 */
final class B9COverlay {

    /** The preferences the position and the visibility of the button are kept in. */
    private static final String PREFS = "b9c_overlay";
    private static final String KEY_HIDDEN = "hidden";
    private static final String KEY_EDGE = "edge";
    private static final String KEY_Y = "y";

    /** The button and the dragon in dp: large enough to find and to hit, small enough to ignore. */
    private static final int SIZE_DP = 46;
    private static final int IMAGE_DP = 26;

    private static final float IDLE_ALPHA = 0.92f;
    private static final float ACTIVE_ALPHA = 1f;
    private static final int TOUCH_SLOP = 8;

    private static boolean enabled = true;
    private static WeakReference<Activity> attached = new WeakReference<>(null);
    private static View button;

    private B9COverlay() {
    }

    /** Whether the patch is to draw the button at all. */
    static void configure(boolean on) {
        enabled = on;
        if (!on) {
            detach(attached.get());
        }
    }

    /** Draws the button on top of the activity, if it belongs to the app and is not hidden. */
    static void attach(Activity activity) {
        if (!enabled || isHidden(activity)) {
            return;
        }
        if (attached.get() == activity && button != null && button.getParent() != null) {
            return;
        }
        detach(attached.get());

        ViewGroup content = contentParent(activity);
        if (content == null) {
            return;
        }

        float density = activity.getResources().getDisplayMetrics().density;
        int size = Math.round(SIZE_DP * density);
        int image = Math.round(IMAGE_DP * density);

        FrameLayout frame = new FrameLayout(activity);
        GradientDrawable background = new GradientDrawable();
        background.setShape(GradientDrawable.OVAL);
        background.setColor(Color.argb(235, 12, 12, 14));
        // A light ring, so the button reads on a dark app and on a light one alike.
        background.setStroke(Math.max(1, Math.round(density)), Color.argb(230, 255, 255, 255));
        frame.setBackground(background);
        frame.setAlpha(IDLE_ALPHA);
        frame.setElevation(8f * density);
        frame.setClickable(true);
        frame.setFocusable(false);

        ImageView dragon = new ImageView(activity);
        if (!B9CEmblem.showOn(dragon, "b9c_dragon_outline", "b9c_dragon", true)) {
            dragon.setImageResource(android.R.drawable.ic_secure);
        }
        dragon.setAdjustViewBounds(true);
        dragon.setColorFilter(Color.WHITE);
        frame.addView(dragon, new FrameLayout.LayoutParams(image, image, Gravity.CENTER));

        SharedPreferences preferences = preferences(activity);
        FrameLayout.LayoutParams params = new FrameLayout.LayoutParams(size, size);
        frame.setLayoutParams(params);
        frame.setOnTouchListener(new Drag(activity, content, size, preferences));

        content.addView(frame, params);
        button = frame;
        attached = new WeakReference<>(activity);

        // The content view has no size before the first layout, so the stored place is applied
        // once it has one.
        frame.post(() -> {
            if (button != frame) {
                return;
            }
            boolean right = preferences.getBoolean(KEY_EDGE, true);
            float y = preferences.getFloat(KEY_Y, 0.5f);
            int height = content.getHeight();
            place(frame, content, size, right, height > 0 ? y : 0.5f);
        });
    }

    static void detach(Activity activity) {
        View view = button;
        if (view == null || (activity != null && attached.get() != activity)) {
            return;
        }
        ViewGroup parent = (ViewGroup) view.getParent();
        if (parent != null) {
            parent.removeView(view);
        }
        button = null;
        attached.clear();
    }

    /** Removes the button, which is what the lock screen needs when the app locks. */
    static void dismissMenu() {
        detach(attached.get());
    }

    /** @return Whether the user hid the button, which lasts until it is shown again. */
    static boolean isHidden(Context context) {
        return preferences(context).getBoolean(KEY_HIDDEN, false);
    }

    /** Hides or shows the button, from the menu. */
    static void setHidden(Context context, boolean hidden) {
        preferences(context).edit().putBoolean(KEY_HIDDEN, hidden).apply();
        if (hidden) {
            dismissMenu();
        }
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

    private static SharedPreferences preferences(Context context) {
        Context application = context.getApplicationContext();
        return (application != null ? application : context)
                .getSharedPreferences(PREFS, Context.MODE_PRIVATE);
    }

    /** @return The largest left margin that keeps the button inside the content view. */
    private static int maxX(ViewGroup content, int size) {
        return Math.max(0, content.getWidth() - size);
    }

    private static int maxY(ViewGroup content, int size) {
        return Math.max(0, content.getHeight() - size);
    }

    private static void place(View view, ViewGroup content, int size, boolean right, float y) {
        int height = content.getHeight();
        int top = height > 0 ? Math.round(y * height) - size / 2 : 0;
        move(view, content, size, right ? maxX(content, size) : 0, top);
    }

    private static void move(View view, ViewGroup content, int size, int x, int y) {
        FrameLayout.LayoutParams params = (FrameLayout.LayoutParams) view.getLayoutParams();
        params.leftMargin = Math.max(0, Math.min(x, maxX(content, size)));
        params.topMargin = Math.max(0, Math.min(y, maxY(content, size)));
        view.setLayoutParams(params);
    }

    /** Dragging, snapping to an edge, a tap for the menu and a double tap to lock. */
    private static final class Drag implements View.OnTouchListener {

        private final Activity activity;
        private final ViewGroup content;
        private final int size;
        private final SharedPreferences preferences;
        private final GestureDetector detector;

        private float downX;
        private float downY;
        private int startX;
        private int startY;
        private boolean dragging;

        Drag(Activity activity, ViewGroup content, int size, SharedPreferences preferences) {
            this.activity = activity;
            this.content = content;
            this.size = size;
            this.preferences = preferences;
            this.detector = new GestureDetector(activity, new GestureDetector.SimpleOnGestureListener() {
                @Override
                public boolean onDown(MotionEvent event) {
                    return true;
                }

                @Override
                public boolean onSingleTapConfirmed(MotionEvent event) {
                    B9CSettingsActivity.start(Drag.this.activity, B9CSettingsActivity.ACTION_MENU);
                    return true;
                }

                @Override
                public boolean onDoubleTap(MotionEvent event) {
                    B9CCrypto.lockNow(Drag.this.activity);
                    return true;
                }
            });
        }

        @Override
        public boolean onTouch(View view, MotionEvent event) {
            detector.onTouchEvent(event);
            switch (event.getActionMasked()) {
                case MotionEvent.ACTION_DOWN:
                    downX = event.getRawX();
                    downY = event.getRawY();
                    startX = view.getLeft();
                    startY = view.getTop();
                    dragging = false;
                    view.setAlpha(ACTIVE_ALPHA);
                    if (view.getParent() != null) {
                        view.getParent().requestDisallowInterceptTouchEvent(true);
                    }
                    return true;

                case MotionEvent.ACTION_MOVE:
                    float dx = event.getRawX() - downX;
                    float dy = event.getRawY() - downY;
                    if (!dragging && Math.hypot(dx, dy) > TOUCH_SLOP) {
                        dragging = true;
                    }
                    if (dragging) {
                        move(view, content, size, startX + (int) dx, startY + (int) dy);
                    }
                    return true;

                case MotionEvent.ACTION_UP:
                    view.setAlpha(IDLE_ALPHA);
                    if (dragging) {
                        snap(view);
                    }
                    return true;

                case MotionEvent.ACTION_CANCEL:
                    view.setAlpha(IDLE_ALPHA);
                    return true;

                default:
                    return true;
            }
        }

        /** Puts the button on the nearest vertical edge and keeps the height it was dropped at. */
        private void snap(View view) {
            int width = content.getWidth();
            int height = content.getHeight();
            boolean right = width == 0 || view.getLeft() + size / 2 > width / 2;
            float y = height == 0 ? 0.5f : (view.getTop() + size / 2f) / height;
            place(view, content, size, right, Math.max(0f, Math.min(1f, y)));
            preferences.edit()
                    .putBoolean(KEY_EDGE, right)
                    .putFloat(KEY_Y, Math.max(0f, Math.min(1f, y)))
                    .apply();
        }
    }
}
