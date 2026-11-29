package app.spicetify.extension.spotify.extensions;

import java.util.List;

final class LyricsWindowTest {
    public static void main(String[] args) {
        List<Long> times = List.of(1000L, 2000L, 2000L, 4000L);
        List<String> words = List.of("One", "Two", "Three", "Four");
        checkWindow(times, words, 0, List.of("", "", "One"));
        checkWindow(times, words, 1000, List.of("", "One", "Two"));
        checkWindow(times, words, 2000, List.of("Two", "Three", "Four"));
        checkWindow(times, words, 9999, List.of("Three", "Four", ""));
        checkWindow(times, words, 1800, List.of("", "One", "Two"));
        checkWindow(List.of(0L), List.of("Solo"), 100, List.of("", "Solo", ""));
    }

    private static void checkWindow(List<Long> times, List<String> words, long position, List<String> expected) {
        int current = LyricsWindow.at(times, position);
        List<String> lines = List.of(LyricsWindow.line(words, current - 1), LyricsWindow.line(words, current),
                LyricsWindow.line(words, current + 1));
        if (!lines.equals(expected)) throw new AssertionError("Unexpected lyric window at " + position + ": " + lines);
    }
}
