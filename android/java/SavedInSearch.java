package app.spicetify.extension.spotify.extensions;

import java.lang.reflect.Field;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

public final class SavedInSearch {
    private static final Map<String, Folder> FOLDERS = new HashMap<>();

    private SavedInSearch() {}

    /** Remember folder names while native result rows still hold their playlist URIs. */
    public static synchronized void captureFolders(List<?> entities) {
        for (Object entity : entities) {
            try {
                if (!Boolean.TRUE.equals(call(entity, "hasPlaylist"))) continue;
                String uri = key((String) call(call(entity, "h"), "getUri"));
                Object playlist = call(entity, "w");
                if (!Boolean.TRUE.equals(call(playlist, "C"))) {
                    FOLDERS.remove(uri);
                    continue;
                }
                Object folder = call(playlist, "q");
                Field name = folder.getClass().getDeclaredField("name_");
                name.setAccessible(true);
                String folderName = (String) name.get(folder);
                String folderUri = (String) call(folder, "getUri");
                if (folderName.isEmpty() || folderUri.isEmpty()) continue;
                FOLDERS.put(uri, new Folder(folderUri, folderName));
            } catch (ReflectiveOperationException | RuntimeException ignored) {
                // An unavailable folder name still allows a direct playlist-name match.
            }
        }
    }

    static final class Folder {
        final String uri;
        final String name;

        Folder(String uri, String name) {
            this.uri = uri;
            this.name = name;
        }
    }

    static synchronized List<?>[] sections(String query, List<?> saved, List<?> destinations, String priority) {
        String normalized = PlaylistSearch.normalize(query);
        try {
            if (!normalized.isEmpty()) {
                String[] words = normalized.split("\\s+");
                Set<String> seen = new HashSet<>();
                saved = rows(matches(normalized, words, saved), seen);
                destinations = rows(matches(normalized, words, destinations), seen);
            }
            if (priority != null) {
                List<?> preferred = prioritize(saved, priority, true);
                destinations = prioritize(destinations, priority, preferred == saved);
                saved = preferred;
            }
        } catch (ReflectiveOperationException | RuntimeException unavailable) {
            // Keep the available native rows if a picker model cannot be read.
        }
        return new List<?>[] {saved, destinations};
    }

    private static List<?> prioritize(List<?> rows, String playlist, boolean promote) throws ReflectiveOperationException {
        List<Object> remaining = new ArrayList<>();
        Object first = null;
        for (Object row : rows) {
            if (playlist.equals(key((String) call(row, "getUri")))) {
                if (first == null) first = row;
            } else {
                remaining.add(row);
            }
        }
        if (first == null) return rows;
        if (promote) remaining.add(0, first);
        return remaining;
    }

    private static List<Match> matches(String query, String[] words, List<?> source) throws ReflectiveOperationException {
        List<Match> results = new ArrayList<>();
        for (Object row : source) {
            String uri = (String) call(row, "getUri");
            if (uri.contains(":folder:")) continue;
            String name = (String) row.getClass().getField("b").get(row);
            String key = key(uri);
            Folder folder = FOLDERS.get(key);
            int score = score(query, words, PlaylistSearch.normalize(name),
                    folder == null ? "" : PlaylistSearch.normalize(folder.name));
            if (score != Integer.MAX_VALUE) results.add(new Match(row, key, score));
        }
        results.sort(Comparator.comparingInt(match -> match.score));
        return results;
    }

    private static int score(String query, String[] words, String title, String folder) {
        int exact = PlaylistSearch.score(query, title);
        if (exact < PlaylistSearch.FUZZY_START) return exact;
        int score = 0;
        for (String token : words) {
            int inTitle = PlaylistSearch.score(token, title);
            int inFolder = PlaylistSearch.score(token, folder);
            int best = Math.min(inTitle, inFolder < PlaylistSearch.FUZZY_START ? 100 + inFolder : inFolder);
            if (best == Integer.MAX_VALUE || (token.length() == 1 && best >= PlaylistSearch.FUZZY_START)) {
                return Integer.MAX_VALUE;
            }
            score += best;
        }
        return 100 + score;
    }

    private static List<?> rows(List<Match> matches, Set<String> seen) {
        List<Object> rows = new ArrayList<>();
        for (Match match : matches) {
            if (seen.add(match.key)) rows.add(match.row);
        }
        return rows;
    }

    private static final class Match {
        final Object row;
        final String key;
        final int score;
        Match(Object row, String key, int score) {
            this.row = row;
            this.key = key;
            this.score = score;
        }
    }

    static synchronized List<?> arrange(List<?> rows, boolean flat, Set<String> collapsed, Set<String> indented,
            Set<String> headers, String priority) throws ReflectiveOperationException {
        Map<String, Object> nativeFolders = new HashMap<>();
        Map<String, List<Object>> children = new HashMap<>();
        Map<String, Object> playlists = new LinkedHashMap<>();
        for (Object row : rows) {
            String uri = (String) call(row, "getUri");
            if (uri.contains(":folder:")) {
                nativeFolders.putIfAbsent(uri, row);
                continue;
            }
            String key = key(uri);
            if (playlists.putIfAbsent(key, row) != null || flat || key.equals(priority)) continue;
            Folder folder = FOLDERS.get(key);
            if (folder != null) children.computeIfAbsent(folder.uri, unused -> new ArrayList<>()).add(row);
        }
        List<Object> sorted = new ArrayList<>();
        Object pinned = playlists.remove(priority);
        if (pinned != null) sorted.add(pinned);
        if (flat) {
            sorted.addAll(playlists.values());
            return sorted;
        }
        for (Map.Entry<String, Object> entry : playlists.entrySet()) {
            Folder folder = FOLDERS.get(entry.getKey());
            if (folder == null) {
                sorted.add(entry.getValue());
            } else if (headers.add(folder.uri)) {
                Object header = nativeFolders.get(folder.uri);
                List<Object> items = children.get(folder.uri);
                if (header == null) {
                    header = Class.forName("p.ov1")
                            .getConstructor(String.class, String.class, String.class, boolean.class, boolean.class,
                                    int.class, int.class)
                            .newInstance(folder.uri, folder.name, folder.uri, false, false, items.size(), 0);
                }
                sorted.add(header);
                if (!collapsed.contains(folder.uri)) {
                    sorted.addAll(items);
                    for (Object item : items) indented.add((String) call(item, "getUri"));
                }
            }
        }
        return sorted;
    }

    static String key(String uri) {
        String playlist = Curation.playlistContext(uri);
        if ("spotify:playlist:37i9dQZF1F5p3rmiWPIYgZ".equals(playlist)
                || uri.equals("spotify:internal:collection:tracks")
                || (uri.startsWith("spotify:user:") && uri.endsWith(":collection"))) return "spotify:collection:tracks";
        return playlist == null ? uri : playlist;
    }

    static Object call(Object target, String method) throws ReflectiveOperationException {
        return target.getClass().getMethod(method).invoke(target);
    }
}
