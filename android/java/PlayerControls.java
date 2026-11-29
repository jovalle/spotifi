package app.spicetify.extension.spotify.extensions;

import android.app.AlertDialog;
import android.content.Context;
import android.graphics.Color;
import android.os.Build;
import android.os.Handler;
import android.os.Looper;
import android.util.Log;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.ImageButton;
import android.widget.LinearLayout;
import android.widget.TextView;
import android.widget.Toast;

import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

public final class PlayerControls {
    private static final Handler MAIN = new Handler(Looper.getMainLooper());
    private static final ExecutorService WORK = Executors.newSingleThreadExecutor();
    static final int ACTIVE = 0xff1ed760;
    private static final int LOVE_RED = 0xfff65363;
    private static final int LIKE_YELLOW = 0xffffd45a;

    private PlayerControls() {}

    public static void toggleMenuLove(Context context, String uri) {
        if (!Curation.isTrack(uri)) return;
        submit(context, store -> new Curation(store).toggleLove(uri)
                ? "Added to Loved Songs" : "Removed from Loved Songs", () -> {});
    }

    static String radioSource() {
        Esperanto.PlayerState state = PlayerBridge.lastState();
        return state == null ? null : Curation.radioSource(state.contextUri, state.contextUrl);
    }

    /** Add to Spotify's trailing header list so its layout reserves room beside the menu. */
    public static List<View> withPlaylistControl(ViewGroup header, View contextTitle, List<View> trailing) {
        try {
            Controls controls = new Controls(header, contextTitle);
            List<View> actions = new ArrayList<>(trailing.size() + 1);
            actions.add(controls.current);
            actions.addAll(trailing);
            header.addOnAttachStateChangeListener(controls);
            if (header.isAttachedToWindow()) controls.onViewAttachedToWindow(header);
            return actions;
        } catch (RuntimeException failure) {
            Log.w("SpotiFi", "Could not attach Now Playing controls", failure);
            return trailing;
        }
    }

    private interface Edit {
        String run(SpotifyStore store) throws Exception;
    }

    private static void submit(Context context, Edit edit, Runnable refresh) {
        WORK.execute(() -> {
            String result;
            try {
                result = edit.run(SpotifyStore.connect());
            } catch (Exception failure) {
                result = message(failure);
            }
            String notice = result;
            MAIN.post(() -> {
                Toast.makeText(context, notice, Toast.LENGTH_SHORT).show();
                refresh.run();
            });
        });
    }

    private static String message(Exception failure) {
        if (failure instanceof Curation.Problem || failure instanceof SpotifyStore.HttpError) return failure.getMessage();
        return "Spotify could not complete the action.";
    }

    static TextView button(Context context, String icon, String description) {
        TextView view = new TextView(context);
        view.setText(icon);
        view.setTextSize(TypedValue.COMPLEX_UNIT_SP, 25);
        view.setGravity(Gravity.CENTER);
        view.setTextColor(Color.WHITE);
        decorateButton(view, description);
        return view;
    }

    static void decorateButton(View view, String description) {
        Context context = view.getContext();
        view.setContentDescription(description);
        view.setFocusable(true);
        if (Build.VERSION.SDK_INT >= 26) view.setTooltipText(description);
        TypedValue background = new TypedValue();
        if (context.getTheme().resolveAttribute(android.R.attr.selectableItemBackgroundBorderless, background, true)) {
            view.setBackgroundResource(background.resourceId);
        }
    }

    static int dp(Context context, int value) {
        return Math.round(value * context.getResources().getDisplayMetrics().density);
    }

    private static final class Controls implements View.OnAttachStateChangeListener, PlayerBridge.StateListener {
        private final View header;
        private final View contextTitle;
        private final int titlePaddingLeft;
        private final int titlePaddingRight;
        private final LinearLayout reactions;
        private final ImageButton love;
        private final ImageButton like;
        private final ImageButton current;
        private final int feedbackId;
        private final android.view.ViewTreeObserver.OnGlobalLayoutListener layout = this::layoutControls;
        private Selection selection;
        private volatile int refreshId;
        private boolean pending;
        private AlertDialog removalPrompt;
        private Boolean liked;
        private Boolean loved;
        private Boolean inCurrent;

        Controls(View header, View contextTitle) {
            this.header = header;
            this.contextTitle = contextTitle;
            titlePaddingLeft = contextTitle.getPaddingLeft();
            titlePaddingRight = contextTitle.getPaddingRight();
            Context context = header.getContext();
            feedbackId = context.getResources().getIdentifier("feedback_buttons_container", "id", context.getPackageName());

            reactions = new LinearLayout(context);
            reactions.setGravity(Gravity.CENTER_VERTICAL);
            reactions.setVisibility(View.GONE);
            love = button(ControlIcon.HEART, "Love", LOVE_RED, () -> react(true));
            like = button(ControlIcon.STAR, "Like", LIKE_YELLOW, () -> react(false));
            int size = dp(context, 48);
            reactions.addView(love, new LinearLayout.LayoutParams(size, size));
            reactions.addView(like, new LinearLayout.LayoutParams(size, size));

            current = button(ControlIcon.CLOSE, "Remove from current playlist", Color.WHITE, this::confirmRemoval);
            current.setVisibility(View.GONE);
        }

        private ImageButton button(int glyph, String description, int color, Runnable action) {
            Context context = header.getContext();
            ImageButton view = new ImageButton(context);
            decorateButton(view, description);
            view.setPadding(0, 0, 0, 0);
            view.setScaleType(android.widget.ImageView.ScaleType.CENTER_INSIDE);
            state(view, glyph, description, color, false);
            view.setEnabled(false);
            view.setOnClickListener(ignored -> action.run());
            return view;
        }

        @Override public void onViewAttachedToWindow(View view) {
            view.getViewTreeObserver().addOnGlobalLayoutListener(layout);
            view.post(this::layoutControls);
            PlayerBridge.addStateListener(this);
            onState(PlayerBridge.lastState());
        }

        private void layoutControls() {
            if (!header.isAttachedToWindow()) return;
            centerContextTitle();
            mountReactions();
        }

        private void centerContextTitle() {
            int width = contextTitle.getWidth() - titlePaddingLeft - titlePaddingRight;
            if (width <= 0) return;
            int imbalance = header.getWidth() - contextTitle.getLeft() - contextTitle.getRight()
                    - titlePaddingLeft + titlePaddingRight;
            // Inset the wider side of the title's existing slot so it stays clear of both button groups.
            int left = titlePaddingLeft + Math.min(Math.max(0, imbalance), width - 1);
            int right = titlePaddingRight + Math.min(Math.max(0, -imbalance), width - 1);
            if (contextTitle.getPaddingLeft() != left || contextTitle.getPaddingRight() != right) {
                contextTitle.setPadding(left, contextTitle.getPaddingTop(), right, contextTitle.getPaddingBottom());
            }
        }

        private void mountReactions() {
            if (!header.isAttachedToWindow() || reactions.getParent() != null || feedbackId == 0) return;
            View target = header.getRootView().findViewById(feedbackId);
            if (!(target instanceof LinearLayout)) return;
            LinearLayout feedback = (LinearLayout) target;
            if (feedback.getChildCount() == 0) return;
            LinearLayout.LayoutParams params = new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            params.gravity = Gravity.CENTER_VERTICAL;
            feedback.addView(reactions, feedback.getChildCount() - 1, params);
        }

        @Override public void onViewDetachedFromWindow(View view) {
            view.getViewTreeObserver().removeOnGlobalLayoutListener(layout);
            PlayerBridge.removeStateListener(this);
            if (removalPrompt != null) removalPrompt.dismiss();
            selection = null;
            refreshId++;
            current.setVisibility(View.GONE);
            reactions.setVisibility(View.GONE);
            ViewGroup previous = (ViewGroup) reactions.getParent();
            if (previous == null) return;
            // A detach callback may run while Android is iterating the original children.
            MAIN.post(() -> {
                if (reactions.getParent() == previous) previous.removeView(reactions);
                mountReactions();
            });
        }

        @Override public void onState(Esperanto.PlayerState state) {
            Selection next = Selection.from(state);
            MAIN.post(() -> {
                if (!header.isAttachedToWindow() || Objects.equals(selection, next)) return;
                selection = next;
                load();
                int visibility = next == null ? View.GONE : View.VISIBLE;
                reactions.setVisibility(visibility);
                current.setVisibility(next != null && next.playlist != null ? View.VISIBLE : View.GONE);
            });
        }

        private void load() {
            if (!header.isAttachedToWindow()) return;
            Selection selected = selection;
            int request = ++refreshId;
            draw(null, null, null);
            if (selected == null) return;
            WORK.execute(() -> {
                if (request != refreshId) return;
                SpotifyStore store;
                try {
                    store = SpotifyStore.connect();
                } catch (Exception unavailable) {
                    return;
                }
                Boolean liked = read(() -> store.liked(selected.track));
                Boolean loved = read(() -> {
                    String playlist = store.lovedPlaylist(false);
                    return playlist != null && store.membership(playlist, selected.track).count > 0;
                });
                Boolean existing = selected.playlist == null ? null
                        : read(() -> store.membership(selected.playlist, selected.track).count > 0);
                MAIN.post(() -> {
                    if (request == refreshId) draw(liked, loved, existing);
                });
            });
        }

        private interface MembershipRead {
            boolean get() throws Exception;
        }

        private static Boolean read(MembershipRead lookup) {
            try {
                return lookup.get();
            } catch (Exception unavailable) {
                return null;
            }
        }

        private void draw(Boolean liked, Boolean loved, Boolean existing) {
            this.liked = liked;
            this.loved = loved;
            inCurrent = existing;
            boolean likeOn = Boolean.TRUE.equals(liked);
            boolean loveOn = Boolean.TRUE.equals(loved);
            boolean currentOn = Boolean.TRUE.equals(existing);
            state(love, ControlIcon.HEART, loveOn ? "Remove Love" : "Love", LOVE_RED, loveOn);
            state(like, ControlIcon.STAR, likeOn ? "Unlike" : "Like", LIKE_YELLOW, likeOn);
            current.setAlpha(currentOn ? 1f : 0.4f);
            updateEnabled();
        }

        private void updateEnabled() {
            love.setEnabled(!pending && loved != null);
            like.setEnabled(!pending && liked != null);
            current.setEnabled(!pending && Boolean.TRUE.equals(inCurrent));
        }

        private void state(ImageButton button, int glyph, String description, int color, boolean active) {
            button.setImageDrawable(new ControlIcon(glyph, dp(button.getContext(), 34), color, active));
            button.setContentDescription(description);
            if (Build.VERSION.SDK_INT >= 26) button.setTooltipText(description);
        }

        private void react(boolean loveAction) {
            Selection selected = selection;
            if (selected == null || pending) return;
            Boolean active = loveAction ? loved : liked;
            if (active == null) return;
            boolean desired = !active;
            submitChange(store -> {
                if (!selected.isCurrent()) throw new Curation.Problem("The playing track changed.");
                Curation curation = new Curation(store);
                if (loveAction) {
                    return curation.setLove(selected.track, desired) ? "Added to Loved Songs" : "Removed from Loved Songs";
                }
                return curation.setLike(selected.track, desired) ? "Added to Liked Songs" : "Removed from Liked Songs";
            });
        }

        private void confirmRemoval() {
            Selection selected = selection;
            if (selected == null || pending || !Boolean.TRUE.equals(inCurrent) || removalPrompt != null) return;
            removalPrompt = new AlertDialog.Builder(header.getContext(), android.R.style.Theme_Material_Dialog_Alert)
                    .setTitle("Remove from playlist?")
                    .setMessage("Remove this song from the current playlist and play the next song.")
                    .setNegativeButton(android.R.string.cancel, null)
                    .setPositiveButton("Remove and skip", (dialog, button) ->
                            submitChange(store -> new Curation(store).removeAndAdvance(
                                    selected.playlist, selected.track, selected::isCurrent, store::advance)))
                    .create();
            removalPrompt.setOnDismissListener(dialog -> removalPrompt = null);
            removalPrompt.show();
            removalPrompt.getButton(AlertDialog.BUTTON_POSITIVE).setTextColor(LOVE_RED);
            removalPrompt.getButton(AlertDialog.BUTTON_NEGATIVE).setTextColor(Color.WHITE);
        }

        private void submitChange(Edit edit) {
            pending = true;
            updateEnabled();
            submit(header.getContext(), edit, () -> {
                pending = false;
                load();
            });
        }
    }

    private static final class Selection {
        final String track;
        final String trackUid;
        final String playlist;
        final String context;
        final String station;

        Selection(Esperanto.PlayerState state, String playlist, String station) {
            track = state.trackUri;
            trackUid = state.trackUid;
            this.playlist = playlist;
            context = state.contextUri;
            this.station = station;
        }

        static Selection from(Esperanto.PlayerState state) {
            if (state == null || state.advertisement || !Curation.isTrack(state.trackUri)) return null;
            String station = Curation.radioSource(state.contextUri, state.contextUrl);
            String playlist = station == null ? Curation.playlistContext(state.contextUri) : station;
            if (playlist == null) playlist = Curation.playlistContext(state.contextUrl);
            return new Selection(state, playlist, station);
        }

        boolean isCurrent() {
            return equals(from(PlayerBridge.lastState()));
        }

        @Override public boolean equals(Object other) {
            if (!(other instanceof Selection)) return false;
            Selection next = (Selection) other;
            return track.equals(next.track) && Objects.equals(trackUid, next.trackUid)
                    && Objects.equals(playlist, next.playlist) && Objects.equals(context, next.context)
                    && Objects.equals(station, next.station);
        }

        @Override public int hashCode() {
            return Objects.hash(track, trackUid, playlist, context, station);
        }
    }
}
