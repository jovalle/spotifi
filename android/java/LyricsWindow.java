package app.spicetify.extension.spotify.extensions;

import java.util.List;

final class LyricsWindow {
    private LyricsWindow() {}

    static int at(List<Long> times, long position) {
        int current = -1;
        while (current + 1 < times.size() && times.get(current + 1) <= position) current++;
        return current;
    }

    static String line(List<String> words, int index) {
        return index >= 0 && index < words.size() ? words.get(index) : "";
    }
}
