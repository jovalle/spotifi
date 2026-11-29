package app.spicetify.extension.spotify.extensions;

import java.io.IOException;
import java.util.function.BooleanSupplier;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

final class Curation {
    private static final String ID = "[0-9A-Za-z]{22}";
    private static final Pattern TRACK = Pattern.compile("spotify:track:" + ID);
    private static final Pattern PLAYLIST = Pattern.compile(
            "spotify:(?:station:)?(?:user:[^:\\s]+:)?playlist:(" + ID + ")");

    interface Store {
        boolean liked(String track) throws Exception;
        void save(String track, boolean value) throws Exception;
        String lovedPlaylist(boolean create) throws Exception;
        Membership membership(String playlist, String track) throws Exception;
        void add(String playlist, String track) throws Exception;
        void remove(String playlist, String track, String snapshot) throws Exception;
    }

    interface NextTrack {
        void advance() throws Exception;
    }

    static final class Membership {
        final int count;
        final String snapshot;

        Membership(int count, String snapshot) {
            this.count = count;
            this.snapshot = snapshot;
        }
    }

    static final class Problem extends IOException {
        Problem(String message) {
            super(message);
        }

        Problem(String message, Exception cause) {
            super(message, cause);
        }
    }

    private final Store store;

    Curation(Store store) {
        this.store = store;
    }

    static boolean isTrack(String uri) {
        return uri != null && TRACK.matcher(uri).matches();
    }

    static String playlistContext(String uri) {
        if (uri == null) return null;
        String target = uri.startsWith("context://") ? uri.substring("context://".length()) : uri;
        Matcher playlist = PLAYLIST.matcher(target);
        return playlist.matches() ? "spotify:playlist:" + playlist.group(1) : null;
    }

    static String radioSource(String context, String url) {
        String source = stationPlaylist(context);
        return source == null ? stationPlaylist(url) : source;
    }

    private static String stationPlaylist(String uri) {
        if (uri == null) return null;
        String target = uri.startsWith("context://") ? uri.substring("context://".length()) : uri;
        return target.startsWith("spotify:station:") ? playlistContext(target) : null;
    }

    boolean toggleLove(String track) throws Exception {
        String playlist = store.lovedPlaylist(true);
        Membership membership = store.membership(playlist, track);
        return writeLove(playlist, track, membership, membership.count == 0);
    }

    boolean setLove(String track, boolean wantLove) throws Exception {
        String playlist = store.lovedPlaylist(wantLove);
        if (playlist == null) return false;
        return writeLove(playlist, track, store.membership(playlist, track), wantLove);
    }

    private boolean writeLove(String playlist, String track, Membership membership, boolean wantLove) throws Exception {
        if (!wantLove) {
            if (membership.count > 0) store.remove(playlist, track, membership.snapshot);
            return false;
        }
        boolean saved = !store.liked(track);
        if (saved) store.save(track, true);
        try {
            if (membership.count == 0) store.add(playlist, track);
        } catch (Exception failure) {
            if (saved) throw new Problem("Liked the track. Could not add it to Loved Songs.", failure);
            throw failure;
        }
        return true;
    }

    boolean setLike(String track, boolean wantLike) throws Exception {
        boolean liked = store.liked(track);
        if (wantLike) {
            if (!liked) store.save(track, true);
            return true;
        }
        boolean clearedLove = false;
        String playlist = store.lovedPlaylist(false);
        if (playlist != null) {
            Membership membership = store.membership(playlist, track);
            if (membership.count > 0) {
                store.remove(playlist, track, membership.snapshot);
                clearedLove = true;
            }
        }
        try {
            if (liked) store.save(track, false);
        } catch (Exception failure) {
            if (clearedLove) throw new Problem("Cleared Love. Could not remove the track from Liked Songs.", failure);
            throw failure;
        }
        return false;
    }

    String removeAndAdvance(String playlist, String track, BooleanSupplier playingTrack, NextTrack next)
            throws Exception {
        if (!playingTrack.getAsBoolean()) throw new Problem("The playing track changed.");
        Membership membership = store.membership(playlist, track);
        if (membership.count == 0) throw new Problem("This song is no longer in the playlist.");
        if (membership.count > 1) throw new Problem("Playlist contains multiple copies. Remove one in the playlist.");
        if (!playingTrack.getAsBoolean()) throw new Problem("The playing track changed.");
        store.remove(playlist, track, membership.snapshot);
        if (playingTrack.getAsBoolean()) {
            try {
                next.advance();
            } catch (Exception failure) {
                throw new Problem("Removed from playlist. Spotify could not move to the next song.", failure);
            }
        }
        return "Removed from current playlist";
    }

    void addToPlaylist(String playlist, String track) throws Exception {
        if (store.membership(playlist, track).count == 0) store.add(playlist, track);
    }
}
