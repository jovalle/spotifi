package app.spicetify.extension.spotify.extensions;

import java.util.HashSet;
import java.util.List;
import java.util.Set;

final class SavedInSearchTest {
    private static final String A = "0123456789abcdefghijkL";
    private static final String B = "9876543210Lkjihgfedcba";

    public static void main(String[] args) throws ReflectiveOperationException {
        Row saved = new Row("spotify:playlist:" + A, "Boleros");
        Row duplicate = new Row("spotify:user:alice:playlist:" + A, "Boleros");
        Row sameName = new Row("spotify:playlist:" + B, "Boleros");
        Row folder = new Row("spotify:user:alice:folder:0011223344556677", "Archivo");
        List<Row> browse = List.of(folder, saved, duplicate, sameName);

        check(SavedInSearch.sections("", browse, List.of(), null)[0] == browse, "blank search keeps native folder browsing");
        check(SavedInSearch.sections("boleros", browse, List.of(), null)[0].equals(List.of(saved, sameName)),
                "duplicate identities collapse and distinct same-named playlists remain");
        check(SavedInSearch.sections("boleros", List.of(saved), List.of(duplicate, sameName), null)[1].equals(List.of(sameName)),
                "the saved section owns any matching destination already shown there");
        SavedInSearch.captureFolders(List.of(new Entity(saved.getUri(), "Árchivo")));
        check(SavedInSearch.sections("archivo", browse, List.of(), null)[0].equals(List.of(saved)),
                "matching a folder returns its playlist row directly");
        Row titleMatch = new Row("spotify:playlist:" + B, "The JAY Collection");
        SavedInSearch.captureFolders(List.of(new Entity(saved.getUri(), "Jay's Picks")));
        List<?>[] jay = SavedInSearch.sections("jay", List.of(saved), List.of(titleMatch), null);
        check(jay[0].equals(List.of(saved)) && jay[1].equals(List.of(titleMatch)),
                "literal titles do not hide playlists matched through a folder");
        check(SavedInSearch.sections("jay bol", browse, List.of(), null)[0].equals(List.of(saved)),
                "search can combine a folder name with part of a playlist title");
        check(SavedInSearch.sections("tc", List.of(saved, titleMatch), List.of(), null)[0].equals(List.of(titleMatch)),
                "Saved In still suggests a fuzzy title on a query with no literal match");
        check(SavedInSearch.sections("bol jay", browse, List.of(), null)[0].equals(List.of(saved)),
                "folder and title words can match in either order");
        check(SavedInSearch.sections("jay", List.of(saved, titleMatch), List.of(), null)[0].equals(List.of(titleMatch, saved)),
                "a title match ranks ahead of a folder match in its section");
        check(SavedInSearch.sections("", List.of(), List.of(titleMatch, saved, duplicate), saved.getUri())[1]
                        .equals(List.of(saved, titleMatch)), "pin the source destination and use one native row");
        List<?>[] pinnedSaved = SavedInSearch.sections("", List.of(titleMatch, saved), List.of(duplicate), saved.getUri());
        check(pinnedSaved[0].equals(List.of(saved, titleMatch)) && pinnedSaved[1].isEmpty(),
                "pin a source already in the Saved In section and remove its duplicate");
        check(SavedInSearch.sections("collection", List.of(), List.of(titleMatch, saved), saved.getUri())[1]
                        .equals(List.of(titleMatch)), "pinning respects a search filter");

        Set<String> indented = new HashSet<>();
        Set<String> headers = new HashSet<>();
        List<Row> recentlyUpdated = List.of(folder, sameName, saved, duplicate);
        check(SavedInSearch.arrange(recentlyUpdated, false, Set.of(), indented, headers, null)
                        .equals(List.of(sameName, folder, saved))
                        && indented.equals(Set.of(saved.getUri())),
                "expanded folders appear at the position of their first child with children indented");
        indented.clear();
        headers.clear();
        check(SavedInSearch.arrange(recentlyUpdated, false, Set.of(folder.getUri()), indented, headers, null)
                        .equals(List.of(sameName, folder)) && indented.isEmpty(),
                "collapsing hides the folder's children");
        headers.clear();
        check(SavedInSearch.arrange(recentlyUpdated, true, Set.of(folder.getUri()), indented, headers, null)
                        .equals(List.of(sameName, saved)) && indented.isEmpty() && headers.isEmpty(),
                "flattening restores the underlying sort order and ignores collapsed folders");
        check(SavedInSearch.arrange(recentlyUpdated, false, Set.of(folder.getUri()), indented, headers, saved.getUri())
                        .equals(List.of(saved, sameName)) && indented.isEmpty() && headers.isEmpty(),
                "pinning shows the source outside its collapsed folder");
    }

    private static void check(boolean ok, String message) {
        if (!ok) throw new AssertionError(message);
    }

    public static final class Row {
        private final String uri;
        public final String b;
        Row(String uri, String name) { this.uri = uri; this.b = name; }
        public String getUri() { return uri; }
    }

    public static final class Entity {
        private final Row info;
        private final Playlist playlist;
        Entity(String uri, String folder) { info = new Row(uri, ""); playlist = new Playlist(folder); }
        public boolean hasPlaylist() { return true; }
        public Row h() { return info; }
        public Playlist w() { return playlist; }
    }

    public static final class Playlist {
        private final Folder folder;
        Playlist(String name) { folder = new Folder(name); }
        public boolean C() { return true; }
        public Folder q() { return folder; }
    }

    public static final class Folder {
        private final String name_;
        Folder(String name) { name_ = name; }
        public String getUri() { return "spotify:user:alice:folder:0011223344556677"; }
    }
}
