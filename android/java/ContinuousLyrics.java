package app.spicetify.extension.spotify.extensions;

import android.app.Activity;
import android.content.Intent;
import android.graphics.Color;
import android.os.Build;
import android.os.Handler;
import android.os.Looper;
import android.view.Gravity;
import android.view.View;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;

import org.json.JSONArray;
import org.json.JSONObject;

import java.lang.ref.WeakReference;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;

public final class ContinuousLyrics {
    private static final Handler MAIN = new Handler(Looper.getMainLooper());
    private static final ExecutorService NETWORK = Executors.newSingleThreadExecutor();

    private static WeakReference<Activity> redirected = new WeakReference<>(null);

    private ContinuousLyrics() {}

    public static void redirectPage(Object page) {
        try {
            Activity activity = (Activity) page.getClass().getField("f").get(page);
            if (activity == null || !activity.getClass().getName().equals("com.spotify.tome.pageactivity.PageActivity")) return;
            MAIN.post(() -> {
                if (activity.isFinishing() || activity.isDestroyed() || redirected.get() == activity) return;
                redirected = new WeakReference<>(activity);
                Intent lyrics = new Intent().setClassName(activity,
                        "com.spotify.lyrics.fullscreenview.page.LyricsFullscreenPageActivity");
                try {
                    activity.startActivity(lyrics);
                    activity.finish();
                } catch (RuntimeException failure) {
                    android.util.Log.w("SpotiFi", "Could not open continuous lyrics.", failure);
                }
            });
        } catch (ReflectiveOperationException | ClassCastException failure) {
            android.util.Log.w("SpotiFi", "Could not open continuous lyrics from the lyrics page.", failure);
        }
    }

    public static void open(Activity activity) {
        new Panel(activity);
    }

    private static final class Panel implements View.OnAttachStateChangeListener, PlayerBridge.StateListener {
        private final LinearLayout root;
        private final TextView status;
        private final ScrollView scroll;
        private final LinearLayout rows;
        private final Runnable timer = this::tick;
        private final List<Long> starts = new ArrayList<>();
        private Future<?> pending;
        private Esperanto.PlayerState state;
        private String uri;
        private int generation;
        private int active = -1;
        private boolean synced;
        private boolean attached;

        Panel(Activity activity) {
            root = new LinearLayout(activity);
            root.setOrientation(LinearLayout.VERTICAL);
            root.setBackgroundColor(0xff171717);
            int inset = PlayerControls.dp(activity, 20);
            root.setPadding(inset, inset, inset, inset);
            root.setOnApplyWindowInsetsListener((view, insets) -> {
                view.setPadding(inset + insets.getSystemWindowInsetLeft(), inset + insets.getSystemWindowInsetTop(),
                        inset + insets.getSystemWindowInsetRight(), inset + insets.getSystemWindowInsetBottom());
                return insets;
            });
            LinearLayout header = new LinearLayout(activity);
            header.setGravity(Gravity.CENTER_VERTICAL);
            TextView title = new TextView(activity);
            title.setText("Lyrics");
            title.setTextColor(Color.WHITE);
            title.setTextSize(24);
            if (Build.VERSION.SDK_INT >= 28) title.setAccessibilityHeading(true);
            header.addView(title, new LinearLayout.LayoutParams(0, -2, 1));
            TextView close = PlayerControls.button(activity, "×", "Close lyrics");
            int touch = PlayerControls.dp(activity, 48);
            header.addView(close, new LinearLayout.LayoutParams(touch, touch));
            close.setOnClickListener(view -> activity.finish());
            root.addView(header);

            status = new TextView(activity);
            status.setTextColor(0xffcccccc);
            status.setAccessibilityLiveRegion(View.ACCESSIBILITY_LIVE_REGION_POLITE);
            status.setText("Waiting for a track…");
            root.addView(status);
            scroll = new ScrollView(activity);
            scroll.setVerticalScrollBarEnabled(false);
            rows = new LinearLayout(activity);
            rows.setOrientation(LinearLayout.VERTICAL);
            scroll.addView(rows);
            root.addView(scroll, new LinearLayout.LayoutParams(-1, 0, 1));
            root.addOnAttachStateChangeListener(this);
            activity.setContentView(root);
        }

        @Override public void onViewAttachedToWindow(View view) {
            attached = true;
            PlayerBridge.addStateListener(this);
            onState(PlayerBridge.lastState());
            tick();
        }

        @Override public void onViewDetachedFromWindow(View view) {
            attached = false;
            PlayerBridge.removeStateListener(this);
            MAIN.removeCallbacks(timer);
            if (pending != null) pending.cancel(true);
            generation++;
            uri = null;
        }

        @Override public void onState(Esperanto.PlayerState current) {
            MAIN.post(() -> {
                if (!attached) return;
                state = current;
                String next = current != null && !current.advertisement && Curation.isTrack(current.trackUri)
                        ? current.trackUri : null;
                if (!Objects.equals(uri, next)) load(next);
            });
        }

        private void load(String next) {
            uri = next;
            int request = ++generation;
            if (pending != null) pending.cancel(true);
            rows.removeAllViews();
            starts.clear();
            synced = false;
            active = -1;
            scroll.scrollTo(0, 0);
            status.setVisibility(View.VISIBLE);
            status.setText(next == null ? "Waiting for a track…" : "Loading lyrics…");
            if (next == null) return;
            pending = NETWORK.submit(() -> {
                try {
                    JSONObject lyrics = new JSONObject(SpotifyStore.lyrics(next)).getJSONObject("lyrics");
                    MAIN.post(() -> {
                        if (attached && request == generation) show(lyrics);
                    });
                } catch (Exception failure) {
                    MAIN.post(() -> {
                        if (attached && request == generation) status.setText("Lyrics are unavailable for this track.");
                    });
                }
            });
        }

        private void show(JSONObject lyrics) {
            if ("CAPPED".equals(lyrics.optString("capStatus"))) {
                status.setText("Spotify’s lyrics limit has been reached.");
                return;
            }
            JSONArray lines = lyrics.optJSONArray("lines");
            if (lines == null || lines.length() == 0) {
                status.setText("Lyrics are unavailable for this track.");
                return;
            }
            String type = lyrics.optString("syncType");
            synced = "LINE_SYNCED".equals(type) || "SYLLABLE_SYNCED".equals(type);
            long last = -1;
            for (int index = 0; index < lines.length(); index++) {
                JSONObject line = lines.optJSONObject(index);
                if (line == null) continue;
                long start = line.optLong("startTimeMs", -1);
                if (start < 0 || start < last) synced = false;
                starts.add(start);
                last = start;
                TextView row = new TextView(root.getContext());
                row.setText(line.optString("words", "♪"));
                row.setTextSize(25);
                int padding = PlayerControls.dp(root.getContext(), 8);
                row.setPadding(0, padding, 0, padding);
                rows.addView(row);
            }
            for (int index = 0; index < rows.getChildCount(); index++) {
                ((TextView) rows.getChildAt(index)).setTextColor(synced ? 0xffaaaaaa : Color.WHITE);
            }
            status.setVisibility(synced ? View.GONE : View.VISIBLE);
            if (!synced) status.setText("These lyrics are not time-synced.");
        }

        private void tick() {
            if (!attached) return;
            if (synced && state != null && uri != null && uri.equals(state.trackUri) && state.position >= 0) {
                long time = state.position;
                if (state.playing && !state.paused && !state.buffering && state.timestamp > 0) {
                    time += Math.max(0, System.currentTimeMillis() - state.timestamp);
                }
                int index = -1;
                while (index + 1 < starts.size() && starts.get(index + 1) <= time) index++;
                if (index != active) {
                    if (active >= 0) ((TextView) rows.getChildAt(active)).setTextColor(0xffaaaaaa);
                    active = index;
                    if (active >= 0) {
                        TextView current = (TextView) rows.getChildAt(active);
                        current.setTextColor(Color.WHITE);
                        scroll.smoothScrollTo(0, Math.max(0, current.getTop() - scroll.getHeight() / 3));
                    }
                }
            }
            MAIN.postDelayed(timer, 250);
        }
    }
}
