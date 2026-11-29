package app.spicetify.extension.spotify.extensions;

final class PlaylistSearchTest {
    public static void main(String[] args) {
        String merengue = PlaylistSearch.normalize("MÉRENGUE Clásico");
        check(merengue.equals("merengue clasico"), "search folds case and accents");
        check(PlaylistSearch.normalize("  Café  ").equals("cafe"), "leading and trailing space is ignored");
        check(PlaylistSearch.score("clasico", merengue) != Integer.MAX_VALUE, "matches inside a name");
        check(PlaylistSearch.score("mc", merengue) < PlaylistSearch.score("mc", "merengueclasico"),
                "initials are preferred over scattered letters");
        check(PlaylistSearch.score("mc", "mc sessions") < PlaylistSearch.score("mc", merengue),
                "literal matches are preferred over abbreviations");
        String longTitle = "classics ".repeat(18) + "JAY";
        check(PlaylistSearch.score("jay", PlaylistSearch.normalize(longTitle))
                        < PlaylistSearch.score("jay", "jazz and yesterday"),
                "a literal title match outranks a fuzzy match regardless of position");
        check(PlaylistSearch.score("jay", "jay") < PlaylistSearch.score("jay", "jay z"),
                "the complete playlist name outranks a longer name with the same prefix");
        check(PlaylistSearch.score("mx", merengue) == Integer.MAX_VALUE, "missing letters do not match");
        check(PlaylistSearch.score("", merengue) == 0, "an empty query keeps every playlist");
    }

    private static void check(boolean condition, String message) {
        if (!condition) throw new AssertionError(message);
    }
}
