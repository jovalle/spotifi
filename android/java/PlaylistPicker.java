package app.spicetify.extension.spotify.extensions;

import android.app.Activity;
import android.app.Dialog;
import android.content.Context;
import android.content.res.ColorStateList;
import android.graphics.Color;
import android.graphics.Insets;
import android.graphics.Typeface;
import android.graphics.drawable.ColorDrawable;
import android.graphics.drawable.GradientDrawable;
import android.graphics.drawable.RippleDrawable;
import android.net.Uri;
import android.os.Build;
import android.os.Handler;
import android.os.Looper;
import android.text.Editable;
import android.text.InputType;
import android.text.TextUtils;
import android.text.TextWatcher;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.view.Window;
import android.view.WindowInsets;
import android.view.WindowManager;
import android.view.accessibility.AccessibilityNodeInfo;
import android.view.inputmethod.EditorInfo;
import android.view.inputmethod.InputMethodManager;
import android.widget.BaseAdapter;
import android.widget.Button;
import android.widget.EditText;
import android.widget.FrameLayout;
import android.widget.ImageButton;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ListView;
import android.widget.TextView;

import app.spicetify.extension.spotify.settings.ArtworkLoader;

import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Objects;
import java.util.Set;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.function.Consumer;

final class PlaylistPicker extends Dialog {
    private static final int SURFACE = 0xff222222;
    private static final int FIELD = 0xff363636;
    private static final int MUTED = 0xffc2c2c2;
    private static final int GREEN = PlayerControls.ACTIVE;
    private static final Handler MAIN = new Handler(Looper.getMainLooper());
    private static final ExecutorService LOADS = Executors.newSingleThreadExecutor();
    private final Set<String> selected = new LinkedHashSet<>();
    private final EditText search;
    private final ImageButton clear;
    private final ListView list;
    private final Results adapter = new Results();
    private final TextView status;
    private final Button retry;
    private final Button add;
    private List<SpotifyStore.Playlist> catalog;
    private Future<?> loading;

    PlaylistPicker(Activity activity, String trackName, Consumer<List<String>> onAdd) {
        super(activity, android.R.style.Theme_Material_NoActionBar);
        Context context = getContext();
        Window window = getWindow();
        window.setBackgroundDrawable(new ColorDrawable(Color.TRANSPARENT));
        window.addFlags(WindowManager.LayoutParams.FLAG_DIM_BEHIND);
        window.setDimAmount(.5f);
        window.setSoftInputMode(WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE
                | WindowManager.LayoutParams.SOFT_INPUT_STATE_ALWAYS_VISIBLE);
        window.setStatusBarColor(Color.TRANSPARENT);
        window.setNavigationBarColor(SURFACE);

        FrameLayout backdrop = new FrameLayout(context);
        backdrop.setOnClickListener(view -> dismiss());
        backdrop.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);
        if (Build.VERSION.SDK_INT >= 30) {
            window.setDecorFitsSystemWindows(false);
            backdrop.setOnApplyWindowInsetsListener((view, insets) -> {
                Insets bars = insets.getInsets(WindowInsets.Type.systemBars() | WindowInsets.Type.displayCutout());
                int keyboard = insets.getInsets(WindowInsets.Type.ime()).bottom;
                view.setPadding(bars.left, bars.top, bars.right, Math.max(bars.bottom, keyboard));
                return insets;
            });
        }
        LinearLayout sheet = new LinearLayout(context) {
            @Override protected void onMeasure(int width, int height) {
                int preferred = Math.max(dp(420), Math.round(getResources().getDisplayMetrics().heightPixels * .74f));
                int available = MeasureSpec.getSize(height);
                super.onMeasure(width, MeasureSpec.makeMeasureSpec(Math.min(preferred, available), MeasureSpec.EXACTLY));
            }
        };
        sheet.setOrientation(LinearLayout.VERTICAL);
        sheet.setClickable(true);
        GradientDrawable surface = shape(SURFACE, 0);
        int corner = dp(20);
        surface.setCornerRadii(new float[] {corner, corner, corner, corner, 0, 0, 0, 0});
        sheet.setBackground(surface);
        if (Build.VERSION.SDK_INT >= 28) sheet.setAccessibilityPaneTitle("Add to playlists");
        backdrop.addView(sheet, new FrameLayout.LayoutParams(-1, -2, Gravity.BOTTOM));

        LinearLayout header = new LinearLayout(context);
        header.setGravity(Gravity.CENTER_VERTICAL);
        header.setPaddingRelative(dp(18), dp(8), dp(6), dp(8));
        LinearLayout heading = new LinearLayout(context);
        heading.setOrientation(LinearLayout.VERTICAL);
        TextView title = text("Add to playlists", 21, Color.WHITE);
        title.setTypeface(Typeface.DEFAULT, Typeface.BOLD);
        if (Build.VERSION.SDK_INT >= 28) title.setAccessibilityHeading(true);
        heading.addView(title);
        if (!trackName.isEmpty()) {
            TextView track = text(trackName, 14, MUTED);
            track.setSingleLine(true);
            track.setEllipsize(TextUtils.TruncateAt.END);
            heading.addView(track);
        }
        header.addView(heading, new LinearLayout.LayoutParams(0, -2, 1));
        ImageButton close = iconButton(ControlIcon.CLOSE, "Close playlist picker");
        close.setOnClickListener(view -> dismiss());
        header.addView(close, new LinearLayout.LayoutParams(dp(48), dp(48)));
        sheet.addView(header, new LinearLayout.LayoutParams(-1, -2));

        LinearLayout field = new LinearLayout(context);
        field.setGravity(Gravity.CENTER_VERTICAL);
        field.setBackground(shape(FIELD, 7));
        ImageView magnifier = new ImageView(context);
        magnifier.setImageDrawable(icon(ControlIcon.SEARCH, 21, MUTED));
        magnifier.setScaleType(ImageView.ScaleType.CENTER);
        magnifier.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);
        field.addView(magnifier, new LinearLayout.LayoutParams(dp(42), dp(48)));
        search = new EditText(context);
        search.setBackground(null);
        search.setPadding(0, 0, 0, 0);
        search.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS);
        search.setSingleLine(true);
        search.setImeOptions(EditorInfo.IME_ACTION_SEARCH | EditorInfo.IME_FLAG_NO_EXTRACT_UI);
        search.setTextSize(16);
        search.setTextColor(Color.WHITE);
        search.setHintTextColor(MUTED);
        search.setHint("Find playlist");
        search.setSelectAllOnFocus(false);
        field.addView(search, new LinearLayout.LayoutParams(0, -1, 1));
        clear = iconButton(ControlIcon.CLOSE, "Clear search");
        clear.setVisibility(View.INVISIBLE);
        clear.setOnClickListener(view -> search.setText(""));
        field.addView(clear, new LinearLayout.LayoutParams(dp(48), dp(48)));
        LinearLayout.LayoutParams fieldParams = new LinearLayout.LayoutParams(-1, dp(48));
        fieldParams.setMargins(dp(14), 0, dp(14), dp(8));
        sheet.addView(field, fieldParams);

        FrameLayout body = new FrameLayout(context);
        list = new ListView(context);
        list.setDivider(null);
        list.setAdapter(adapter);
        list.setVerticalScrollBarEnabled(false);
        body.addView(list, new FrameLayout.LayoutParams(-1, -1));
        LinearLayout empty = new LinearLayout(context);
        empty.setGravity(Gravity.CENTER);
        empty.setOrientation(LinearLayout.VERTICAL);
        empty.setPadding(dp(20), 0, dp(20), 0);
        status = text("", 14, MUTED);
        status.setGravity(Gravity.CENTER);
        status.setAccessibilityLiveRegion(View.ACCESSIBILITY_LIVE_REGION_POLITE);
        empty.addView(status, new LinearLayout.LayoutParams(-1, -2));
        retry = new Button(context);
        retry.setText("Try again");
        retry.setAllCaps(false);
        retry.setOnClickListener(view -> load());
        empty.addView(retry);
        body.addView(empty, new FrameLayout.LayoutParams(-1, -1));
        list.setEmptyView(empty);
        sheet.addView(body, new LinearLayout.LayoutParams(-1, 0, 1));

        FrameLayout actions = new FrameLayout(context);
        actions.setPadding(dp(14), dp(8), dp(14), dp(12));
        add = new Button(context);
        add.setAllCaps(false);
        add.setTextSize(16);
        add.setTypeface(Typeface.DEFAULT, Typeface.BOLD);
        add.setPadding(dp(32), 0, dp(32), 0);
        add.setOnClickListener(view -> {
            if (selected.isEmpty()) return;
            onAdd.accept(new ArrayList<>(selected));
            dismiss();
        });
        actions.addView(add, new FrameLayout.LayoutParams(-2, dp(48), Gravity.CENTER));
        sheet.addView(actions, new LinearLayout.LayoutParams(-1, -2));
        updateAdd();

        search.addTextChangedListener(new TextWatcher() {
            @Override public void beforeTextChanged(CharSequence value, int start, int count, int after) {}
            @Override public void onTextChanged(CharSequence value, int start, int before, int count) {
                clear.setVisibility(value.length() == 0 ? View.INVISIBLE : View.VISIBLE);
                if (catalog != null) filter(value.toString());
            }
            @Override public void afterTextChanged(Editable value) {}
        });
        search.setOnEditorActionListener((view, action, event) -> {
            if (action != EditorInfo.IME_ACTION_SEARCH) return false;
            context.getSystemService(InputMethodManager.class).hideSoftInputFromWindow(view.getWindowToken(), 0);
            return true;
        });

        setContentView(backdrop);
        setOnDismissListener(dialog -> {
            if (loading != null) loading.cancel(true);
        });
    }

    void open() {
        getWindow().setLayout(-1, -1);
        search.requestFocus();
        show();
        load();
    }

    private void load() {
        retry.setVisibility(View.GONE);
        status.setText("Loading playlists…");
        loading = LOADS.submit(() -> {
            try {
                List<SpotifyStore.Playlist> results = SpotifyStore.connect().editablePlaylists();
                MAIN.post(() -> {
                    if (!isShowing()) return;
                    catalog = results;
                    filter(search.getText().toString());
                });
            } catch (InterruptedException cancelled) {
                Thread.currentThread().interrupt();
            } catch (Exception failure) {
                MAIN.post(() -> {
                    if (!isShowing()) return;
                    status.setText("Couldn’t load your playlists.");
                    retry.setVisibility(View.VISIBLE);
                });
            }
        });
    }

    private void filter(String text) {
        String query = PlaylistSearch.normalize(text);
        List<SpotifyStore.Playlist> results = catalog;
        if (!query.isEmpty()) {
            List<Match> matches = new ArrayList<>();
            for (SpotifyStore.Playlist playlist : catalog) {
                int score = PlaylistSearch.score(query, playlist.searchName);
                if (score != Integer.MAX_VALUE) matches.add(new Match(playlist, score));
            }
            matches.sort(Comparator.comparingInt((Match match) -> match.score)
                    .thenComparing(match -> match.playlist.name, String.CASE_INSENSITIVE_ORDER));
            results = new ArrayList<>(matches.size());
            for (Match match : matches) results.add(match.playlist);
        }
        status.setText(catalog.isEmpty() ? "No editable playlists." : "No matching playlists.");
        adapter.items = results;
        adapter.notifyDataSetChanged();
        list.setSelection(0);
    }

    private void updateAdd() {
        int count = selected.size();
        add.setEnabled(count != 0);
        add.setText(count == 0 ? "Add" : "Add (" + count + ")");
        add.setTextColor(count == 0 ? MUTED : Color.BLACK);
        add.setBackground(new RippleDrawable(ColorStateList.valueOf(0x26000000),
                shape(count == 0 ? FIELD : GREEN, 24), null));
    }

    private int dp(int size) { return PlayerControls.dp(getContext(), size); }

    private TextView text(String content, int size, int color) {
        TextView text = new TextView(getContext());
        text.setText(content);
        text.setTextSize(size);
        text.setTextColor(color);
        return text;
    }

    private GradientDrawable shape(int color, int radius) {
        GradientDrawable shape = new GradientDrawable();
        shape.setColor(color);
        shape.setCornerRadius(dp(radius));
        return shape;
    }

    private ControlIcon icon(int symbol, int size, int color) {
        return new ControlIcon(symbol, dp(size), color, false);
    }

    private ImageButton iconButton(int symbol, String description) {
        ImageButton button = new ImageButton(getContext());
        PlayerControls.decorateButton(button, description);
        button.setImageDrawable(icon(symbol, 24, Color.WHITE));
        button.setScaleType(ImageView.ScaleType.CENTER);
        button.setPadding(0, 0, 0, 0);
        return button;
    }

    private static String coverUrl(String image) {
        if (image == null) return null;
        if (image.matches("spotify:image:[0-9a-fA-F]{40}")) {
            return "https://i.scdn.co/image/" + image.substring("spotify:image:".length());
        }
        if (image.matches("spotify:mosaic:[0-9a-fA-F]{80,160}")) {
            return "https://mosaic.scdn.co/300/" + image.substring("spotify:mosaic:".length());
        }
        Uri uri = Uri.parse(image);
        String host = uri.getHost();
        return "https".equals(uri.getScheme()) && host != null
                && (host.endsWith(".scdn.co") || host.endsWith(".spotifycdn.com")) ? image : null;
    }

    private final class PlaylistRow extends LinearLayout {
        private final ImageView cover;
        private final TextView name;
        private final TextView count;
        private final ImageView indicator;
        private String uri;
        private boolean checked;

        PlaylistRow() {
            super(PlaylistPicker.this.getContext());
            setGravity(Gravity.CENTER_VERTICAL);
            setPaddingRelative(dp(14), dp(8), dp(14), dp(8));
            setMinimumHeight(dp(64));
            setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_YES);
            setBackground(new RippleDrawable(ColorStateList.valueOf(0x22ffffff), null, new ColorDrawable(Color.WHITE)));
            setOnClickListener(view -> {
                if (!selected.add(uri)) selected.remove(uri);
                setChecked(selected.contains(uri));
                updateAdd();
            });
            setAccessibilityDelegate(new View.AccessibilityDelegate() {
                @Override public void onInitializeAccessibilityNodeInfo(View view, AccessibilityNodeInfo info) {
                    super.onInitializeAccessibilityNodeInfo(view, info);
                    info.setClassName("android.widget.CheckBox");
                    info.setCheckable(true);
                    info.setChecked(checked);
                }
            });
            cover = new ImageView(getContext());
            cover.setBackground(shape(FIELD, 4));
            cover.setClipToOutline(true);
            cover.setImageDrawable(icon(ControlIcon.MUSIC, 25, MUTED));
            cover.setScaleType(ImageView.ScaleType.CENTER);
            cover.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);
            addView(cover, new LinearLayout.LayoutParams(dp(48), dp(48)));

            LinearLayout labels = new LinearLayout(getContext());
            labels.setOrientation(LinearLayout.VERTICAL);
            labels.setPaddingRelative(dp(12), 0, dp(12), 0);
            labels.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO_HIDE_DESCENDANTS);
            name = text("", 16, Color.WHITE);
            name.setMaxLines(2);
            name.setEllipsize(TextUtils.TruncateAt.END);
            labels.addView(name);
            count = text("", 13, MUTED);
            labels.addView(count);
            addView(labels, new LinearLayout.LayoutParams(0, -2, 1));
            indicator = new ImageView(getContext());
            indicator.setScaleType(ImageView.ScaleType.CENTER);
            indicator.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);
            addView(indicator, new LinearLayout.LayoutParams(dp(30), dp(30)));
        }

        void bind(SpotifyStore.Playlist playlist) {
            uri = playlist.uri;
            name.setText(playlist.name);
            String details = playlist.count == 1 ? "1 song" : String.format(java.util.Locale.getDefault(), "%,d songs", playlist.count);
            count.setText(details);
            setContentDescription(playlist.name + ", " + details);
            String image = coverUrl(playlist.image);
            if (!Objects.equals(image, cover.getTag())) {
                ArtworkLoader.into(cover, image, dp(48), icon(ControlIcon.MUSIC, 25, MUTED));
            }
            setChecked(selected.contains(playlist.uri));
        }

        void setChecked(boolean value) {
            checked = value;
            indicator.setImageDrawable(icon(value ? ControlIcon.CHECKED : ControlIcon.CHECKBOX, 24, value ? GREEN : MUTED));
        }
    }

    private final class Results extends BaseAdapter {
        List<SpotifyStore.Playlist> items = Collections.emptyList();

        @Override public int getCount() { return items.size(); }
        @Override public Object getItem(int position) { return items.get(position); }
        @Override public long getItemId(int position) { return position; }
        @Override public View getView(int position, View convertView, ViewGroup parent) {
            PlaylistRow row = convertView instanceof PlaylistRow ? (PlaylistRow) convertView : new PlaylistRow();
            row.bind(items.get(position));
            return row;
        }
    }

    private static final class Match {
        final SpotifyStore.Playlist playlist;
        final int score;

        Match(SpotifyStore.Playlist playlist, int score) {
            this.playlist = playlist;
            this.score = score;
        }
    }
}
