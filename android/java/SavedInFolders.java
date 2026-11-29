package app.spicetify.extension.spotify.extensions;

import android.content.Context;
import android.content.SharedPreferences;
import android.content.res.ColorStateList;
import android.graphics.Color;
import android.view.View;
import android.widget.LinearLayout;
import android.widget.Switch;
import java.lang.ref.WeakReference;
import java.lang.reflect.Method;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

public final class SavedInFolders {
    private static final String FLATTEN = "flatten_folders";
    private static final Set<String> collapsed = new HashSet<>();
    private static WeakReference<List<?>> browse = new WeakReference<>(null);
    private static List<?> displayed;
    private static Set<String> indented = new HashSet<>();
    private static Set<String> headers = new HashSet<>();
    private static Object revision;
    private static Method readRevision;
    private static Method writeRevision;
    private static int version;
    private static Boolean flatten;

    private SavedInFolders() {}

    public static List<?>[] sections(String query, List<?> saved, List<?> destinations) {
        return SavedInSearch.sections(query, saved, destinations, PlayerControls.radioSource());
    }

    public static List<?> withRadioSource(List<?> sections, Object model) {
        String source = PlayerControls.radioSource();
        if (source == null) return sections;
        try {
            Object state = model.getClass().getField("a").get(model);
            String query = (String) state.getClass().getField("a").get(state);
            if (!query.isBlank()) return sections;
            List<?> saved = (List<?>) state.getClass().getField("k").get(state);
            List<?> destinations = (List<?>) state.getClass().getField("l").get(state);
            boolean alreadySaved = startsWith(saved, source);
            List<?> original = alreadySaved ? saved : destinations;
            if (!alreadySaved && !startsWith(destinations, source)) return sections;

            Class<?> persistent = Class.forName("p.j0a0");
            Method render = Class.forName("p.flt1").getMethod("p", model.getClass(), String.class,
                    persistent, int.class, int.class);
            int type = alreadySaved ? 2 : 3;
            String replaced = alreadySaved ? "curated-section" : "destinations-section";
            int offset = alreadySaved ? 0 : saved.size();
            Object top = render.invoke(null, model, "radio-source-section",
                    persistent(List.of(original.get(0))), offset, type);
            List<Object> result = new ArrayList<>(sections.size() + 1);
            boolean inserted = false;
            boolean replacedSection = false;
            for (Object section : sections) {
                String id = (String) section.getClass().getField("a").get(section);
                if (!inserted && ("curated-section".equals(id) || "destinations-section".equals(id))) {
                    result.add(top);
                    inserted = true;
                }
                if (replaced.equals(id)) {
                    section = render.invoke(null, model, id,
                            persistent(original.subList(1, original.size())), offset, type);
                    replacedSection = true;
                }
                result.add(section);
            }
            if (replacedSection) return persistent(result);
        } catch (ReflectiveOperationException | RuntimeException ignored) {
            // The source still appears first in its native section if the layout differs.
        }
        return sections;
    }

    private static boolean startsWith(List<?> rows, String source) throws ReflectiveOperationException {
        return !rows.isEmpty() && source.equals(SavedInSearch.key((String) SavedInSearch.call(rows.get(0), "getUri")));
    }

    private static List<?> persistent(Iterable<?> rows) throws ReflectiveOperationException {
        return (List<?>) Class.forName("p.cpt1").getMethod("t", Iterable.class).invoke(null, rows);
    }

    public static void mark(Object model, String section, List<?> rows) {
        if (!"destinations-section".equals(section)) return;
        try {
            Object state = model.getClass().getField("a").get(model);
            String query = (String) state.getClass().getField("a").get(state);
            List<?> source = query.isBlank() ? rows : null;
            if (browse.get() == source) return;
            browse = new WeakReference<>(source);
            displayed = null;
            indented.clear();
            headers.clear();
        } catch (ReflectiveOperationException | RuntimeException ignored) {
        }
    }

    public static List<?> visible(List<?> rows) {
        if (browse.get() != rows) return rows;
        try {
            if (revision == null) {
                revision = Class.forName("p.aj71").getMethod("J", Object.class).invoke(null, version);
                readRevision = revision.getClass().getMethod("getValue");
                writeRevision = revision.getClass().getMethod("setValue", Object.class);
            }
            readRevision.invoke(revision);
            if (displayed != null) return displayed;
            indented.clear();
            headers.clear();
            List<?> arranged = SavedInSearch.arrange(rows, flatten(), collapsed, indented, headers,
                    PlayerControls.radioSource());
            displayed = persistent(arranged);
            return displayed;
        } catch (ReflectiveOperationException | RuntimeException ignored) {
            return rows;
        }
    }

    public static float indent(Object row) {
        try {
            return indented.contains(SavedInSearch.call(row, "getUri")) ? 16 : 0;
        } catch (ReflectiveOperationException | RuntimeException ignored) {
            return 0;
        }
    }

    public static boolean toggle(Object row) {
        try {
            String uri = (String) SavedInSearch.call(row, "getUri");
            if (!headers.contains(uri)) return false;
            if (!collapsed.add(uri)) collapsed.remove(uri);
            refresh();
            return true;
        } catch (ReflectiveOperationException | RuntimeException ignored) {
            return false;
        }
    }

    public static void addSortOption(View view) {
        if (!(view instanceof LinearLayout)) return;
        Switch option = new Switch(view.getContext());
        option.setText("Flatten folders");
        option.setTextColor(Color.WHITE);
        option.setTextSize(16);
        int[][] switchStates = {{android.R.attr.state_checked}, {}};
        option.setThumbTintList(new ColorStateList(switchStates, new int[] {0xff1ed760, 0xffb3b3b3}));
        option.setTrackTintList(new ColorStateList(switchStates, new int[] {0xff1d5030, 0xff535353}));
        float density = view.getResources().getDisplayMetrics().density;
        int padding = Math.round(16 * density);
        option.setPaddingRelative(padding, 0, padding, 0);
        option.setMinHeight(Math.round(48 * density));
        option.setChecked(flatten());
        option.setOnCheckedChangeListener((button, enabled) -> {
            flatten = enabled;
            SharedPreferences prefs = preferences();
            if (prefs != null) prefs.edit().putBoolean(FLATTEN, enabled).apply();
            try {
                refresh();
            } catch (ReflectiveOperationException ignored) {
            }
        });
        ((LinearLayout) view).addView(option);
    }

    private static boolean flatten() {
        if (flatten == null) {
            SharedPreferences prefs = preferences();
            flatten = prefs != null && prefs.getBoolean(FLATTEN, false);
        }
        return flatten;
    }

    private static SharedPreferences preferences() {
        Context context = Extensions.appContext();
        return context == null ? null : context.getSharedPreferences("spotifi.savedin", Context.MODE_PRIVATE);
    }

    private static void refresh() throws ReflectiveOperationException {
        displayed = null;
        if (writeRevision != null) writeRevision.invoke(revision, ++version);
    }
}
