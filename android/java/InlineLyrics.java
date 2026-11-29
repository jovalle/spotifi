package app.spicetify.extension.spotify.extensions;

import android.graphics.Color;
import android.graphics.Typeface;
import android.os.Handler;
import android.os.Looper;
import android.text.TextUtils;
import android.util.Log;
import android.view.Gravity;
import android.view.View;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.TextView;

import java.lang.reflect.Field;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Objects;
import java.util.Set;

public final class InlineLyrics extends FrameLayout implements PlayerBridge.StateListener {
    private static final Handler MAIN = new Handler(Looper.getMainLooper());
    private static final Set<InlineLyrics> VIEWS = new LinkedHashSet<>();

    private final View stock;
    private final int stockAccessibility;
    private final LinearLayout overlay;
    private final TextView[] window = new TextView[3];
    private final Runnable timer = this::tick;
    private final List<Long> starts = new ArrayList<>();
    private final List<String> words = new ArrayList<>();
    private Esperanto.PlayerState state;
    private List<?> nativeLines;
    private List<?> nativeTranslation;
    private String track;
    private int active = Integer.MIN_VALUE;

    private InlineLyrics(View stock) {
        super(stock.getContext());
        this.stock = stock;
        stockAccessibility = stock.getImportantForAccessibility();
        addView(stock, new LayoutParams(-1, -2));
        overlay = new LinearLayout(getContext());
        overlay.setOrientation(LinearLayout.VERTICAL);
        int padding = PlayerControls.dp(getContext(), 8);
        overlay.setPaddingRelative(padding, 0, padding, 0);
        for (int slot = 0; slot < window.length; slot++) {
            TextView line = new TextView(getContext());
            line.setSingleLine();
            line.setEllipsize(TextUtils.TruncateAt.END);
            line.setTextSize(slot == 1 ? 16 : 14);
            line.setTextColor(slot == 1 ? Color.WHITE : 0xffdfdfdf);
            if (slot == 1) line.setTypeface(line.getTypeface(), Typeface.BOLD);
            window[slot] = line;
            overlay.addView(line, new LinearLayout.LayoutParams(-1, -2));
        }
        overlay.setVisibility(GONE);
        addView(overlay, new LayoutParams(-1, -2, Gravity.CENTER_VERTICAL));
        stock.addOnLayoutChangeListener((view, l, t, r, b, oldL, oldT, oldR, oldB) -> MAIN.post(this::render));
    }

    public static View wrap(View stock) {
        return new InlineLyrics(stock);
    }

    /** Receives the same track and lyric lines Spotify is about to give the inline renderer. */
    public static void publish(Object model, Object config) {
        if (VIEWS.isEmpty()) return;
        try {
            Class<?> type = model.getClass();
            String track = (String) type.getField("a").get(model);
            if (!Curation.isTrack(track)) track = (String) type.getField("b").get(model);
            Object lyrics = type.getField("c").get(model);
            Class<?> lyricType = lyrics.getClass();
            int syncMode = lyricType.getField("b").getInt(lyrics);
            boolean capped = lyricType.getField("h").getInt(lyrics) == 3;
            List<?> lines = !capped && (syncMode == 2 || syncMode == 3)
                    ? (List<?>) lyricType.getField("a").get(lyrics) : List.of();
            List<?> translation = List.of();
            if (!lines.isEmpty() && config.getClass().getField("d").getInt(config) == 3) {
                List<?> translations = (List<?>) lyricType.getField("c").get(lyrics);
                if (!translations.isEmpty() && translations.get(0) != null) {
                    Object selected = translations.get(0);
                    translation = (List<?>) selected.getClass().getField("b").get(selected);
                }
            }
            String uri = track;
            List<?> selectedTranslation = translation;
            MAIN.post(() -> {
                for (InlineLyrics view : VIEWS) view.setLines(uri, lines, selectedTranslation);
            });
        } catch (ReflectiveOperationException | RuntimeException failure) {
            Log.w("SpotiFi", "Could not read the inline lyrics model", failure);
        }
    }

    @Override protected void onAttachedToWindow() {
        super.onAttachedToWindow();
        VIEWS.add(this);
        PlayerBridge.addStateListener(this);
        state = PlayerBridge.lastState();
        tick();
    }

    @Override protected void onDetachedFromWindow() {
        VIEWS.remove(this);
        PlayerBridge.removeStateListener(this);
        MAIN.removeCallbacks(timer);
        state = null;
        updateVisibility(false);
        super.onDetachedFromWindow();
    }

    @Override public void onState(Esperanto.PlayerState current) {
        MAIN.post(() -> {
            if (!isAttachedToWindow()) return;
            state = current;
            render();
        });
    }

    private void setLines(String uri, List<?> source, List<?> translation) {
        if (Objects.equals(track, uri) && nativeLines == source && nativeTranslation == translation) return;
        track = uri;
        nativeLines = source;
        nativeTranslation = translation;
        active = Integer.MIN_VALUE;
        starts.clear();
        words.clear();
        if (Curation.isTrack(uri) && source != null && !source.isEmpty()) {
            try {
                Class<?> type = source.get(0).getClass();
                Field time = type.getField("a");
                Field text = type.getField("b");
                for (Object line : source) {
                    long start = time.getLong(line);
                    if (start < 0 || (!starts.isEmpty() && start < starts.get(starts.size() - 1))) {
                        starts.clear();
                        break;
                    }
                    Object translated = starts.size() < translation.size() ? translation.get(starts.size()) : null;
                    starts.add(start);
                    words.add(translated instanceof String && !((String) translated).isEmpty()
                            ? (String) translated : (String) text.get(line));
                }
            } catch (ReflectiveOperationException | RuntimeException failure) {
                starts.clear();
                Log.w("SpotiFi", "Could not read the inline lyric lines", failure);
            }
        }
        render();
    }

    private void tick() {
        render();
        MAIN.postDelayed(timer, 250);
    }

    private void render() {
        if (!isAttachedToWindow()) return;
        boolean show = !starts.isEmpty() && stock.getHeight() > 0 && stock.getVisibility() == VISIBLE
                && state != null && !state.advertisement && track.equals(state.trackUri) && state.position >= 0;
        updateVisibility(show);
        if (!show) return;
        long position = state.position;
        if (state.playing && !state.paused && !state.buffering && state.timestamp > 0) {
            position += Math.max(0, System.currentTimeMillis() - state.timestamp);
        }
        int index = LyricsWindow.at(starts, position);
        if (index == active) return;
        active = index;
        for (int slot = 0; slot < window.length; slot++) {
            window[slot].setText(LyricsWindow.line(words, index + slot - 1));
        }
    }

    private void updateVisibility(boolean show) {
        int visibility = show ? VISIBLE : GONE;
        if (overlay.getVisibility() == visibility) return;
        overlay.setVisibility(visibility);
        stock.setAlpha(show ? 0f : 1f);
        stock.setImportantForAccessibility(show ? IMPORTANT_FOR_ACCESSIBILITY_NO_HIDE_DESCENDANTS : stockAccessibility);
    }
}
