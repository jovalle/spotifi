package app.spicetify.extension.spotify.extensions;

import java.text.Normalizer;
import java.util.Locale;
import java.util.regex.Pattern;

final class PlaylistSearch {
    static final int FUZZY_START = 10_000;
    private static final Pattern MARKS = Pattern.compile("\\p{M}+");

    private PlaylistSearch() {}

    static String normalize(String value) {
        String decomposed = Normalizer.normalize(value.trim(), Normalizer.Form.NFKD);
        return MARKS.matcher(decomposed).replaceAll("").toLowerCase(Locale.ROOT);
    }

    // Match the desktop picker: literal text first, then initials and close subsequences.
    static int score(String query, String name) {
        if (query.isEmpty() || name.equals(query)) return 0;
        int exact = name.indexOf(query);
        if (exact >= 0) return 1 + Math.min(exact, FUZZY_START - 2);

        int matched = 0;
        int previous = -1;
        int score = 0;
        for (int index = 0; index < name.length() && matched < query.length(); index++) {
            if (name.charAt(index) != query.charAt(matched)) continue;
            boolean wordStart = index == 0 || Character.isWhitespace(name.charAt(index - 1))
                    || "_-/.".indexOf(name.charAt(index - 1)) >= 0;
            score += index - previous - 1 - (wordStart ? 2 : 0);
            previous = index;
            matched++;
        }
        return matched == query.length() ? FUZZY_START + Math.max(0, score) : Integer.MAX_VALUE;
    }
}
