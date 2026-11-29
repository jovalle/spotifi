package app.spicetify.extension.spotify.extensions;

final class CurationTest {
    private static final String TRACK = "spotify:track:0123456789abcdefghijkL";
    private static final String LOVED = "spotify:playlist:9876543210Lkjihgfedcba";
    private static final String PLAYLIST = "spotify:playlist:0123456789abcdefghijkL";

    public static void main(String[] args) throws Exception {
        Store store = new Store();
        Curation curation = new Curation(store);
        check(curation.toggleLove(TRACK), "Love should turn on");
        check(store.liked && store.count == 1, "Love must also save the track");
        check(!curation.toggleLove(TRACK), "Love should turn off");
        check(store.liked && store.count == 0, "Unloving must keep the Like");
        curation.toggleLove(TRACK);
        check(!curation.setLike(TRACK, false), "Like should turn off");
        check(!store.liked && store.count == 0, "Unliking must also clear Love");

        check(PLAYLIST.equals(Curation.playlistContext(PLAYLIST)), "direct playlist");
        String radio = PLAYLIST.replace("spotify:playlist:", "spotify:station:playlist:");
        check(PLAYLIST.equals(Curation.playlistContext(radio)), "playlist radio");
        check(PLAYLIST.equals(Curation.playlistContext("context://" + radio)), "playlist radio URL");
        String ownedRadio = radio.replace("station:playlist:", "station:user:owner:playlist:");
        check(PLAYLIST.equals(Curation.playlistContext(ownedRadio)), "owner-qualified playlist radio");
        check(PLAYLIST.equals(Curation.radioSource(PLAYLIST, "context://" + ownedRadio)),
                "a playlist-qualified station in the context URL identifies the radio source");
        check(Curation.radioSource(PLAYLIST, PLAYLIST) == null, "direct playback does not pin the playlist");
        check(Curation.playlistContext("spotify:station:user:owner:top:tracks") == null, "top tracks radio");
        check(Curation.playlistContext(TRACK.replace("spotify:track:", "spotify:station:track:")) == null,
                "track radio has no target playlist");
        check(Curation.radioSource("spotify:station:track:0123456789abcdefghijkL", null) == null,
                "track radio has no source playlist");
        curation.addToPlaylist(PLAYLIST, TRACK);
        check(store.count == 1, "new track should be added");
        store.count = 2;
        try {
            curation.removeAndAdvance(PLAYLIST, TRACK, () -> true, () -> {
                throw new AssertionError("an ambiguous removal must not skip");
            });
            throw new AssertionError("ambiguous removal succeeded");
        } catch (Curation.Problem expected) {
            check(store.count == 2, "remove-and-advance preserves ambiguous duplicates");
        }
        store.count = 1;
        try {
            curation.removeAndAdvance(PLAYLIST, TRACK, () -> false, () -> {
                throw new AssertionError("a stale confirmation must not skip");
            });
            throw new AssertionError("stale confirmation succeeded");
        } catch (Curation.Problem expected) {
            check(store.count == 1, "a stale confirmation must not remove");
        }
        check(curation.removeAndAdvance(PLAYLIST, TRACK, () -> store.count == 1, () -> {
            throw new AssertionError("do not skip after playback already changed");
        }).equals("Removed from current playlist"), "a completed removal remains a success");
        store.count = 1;
        check(curation.removeAndAdvance(PLAYLIST, TRACK, () -> true, () -> {
            check(store.count == 0, "skip only after removal completes");
            store.advanced = true;
        }).equals("Removed from current playlist") && store.advanced, "successful removal advances");
        check("snapshot".equals(store.lastSnapshot), "remove must use the snapshot from the read");
        try {
            curation.removeAndAdvance(PLAYLIST, TRACK, () -> true, () -> {
                throw new AssertionError("a song already absent must not skip");
            });
            throw new AssertionError("already absent removal reported success");
        } catch (Curation.Problem expected) {
            check(store.count == 0, "an absent song stays absent");
        }
        store.count = 1;
        store.failRemove = true;
        try {
            curation.removeAndAdvance(PLAYLIST, TRACK, () -> true, () -> {
                throw new AssertionError("a failed removal must not skip");
            });
            throw new AssertionError("failed removal reported success");
        } catch (java.io.IOException expected) {
            check(store.count == 1, "failed removal leaves membership intact");
        }
        store.failRemove = false;
        try {
            curation.removeAndAdvance(PLAYLIST, TRACK, () -> true, () -> {
                throw new java.io.IOException("skip unavailable");
            });
            throw new AssertionError("failed skip reported success");
        } catch (Curation.Problem expected) {
            check(store.count == 0 && expected.getMessage().startsWith("Removed from playlist."),
                    "a failed skip reports the already completed removal");
        }

        store.count = 0;
        curation.setLove(TRACK, true);
        curation.removeAndAdvance(LOVED, TRACK, () -> true, () -> {});
        check(store.liked && store.count == 0, "removing from Loved Songs preserves Like");
        curation.setLove(TRACK, true);
        check(store.count == 1, "an explicit Love should not toggle or add a duplicate");
        curation.setLike(TRACK, false);
        store.failAdd = true;
        try {
            curation.toggleLove(TRACK);
            throw new AssertionError("failed playlist write reported success");
        } catch (Curation.Problem expected) {
            check(store.liked && store.count == 0, "partial Love leaves the successfully saved Like");
            check(expected.getMessage().startsWith("Liked the track."), "partial result must be reported");
        }
    }

    private static void check(boolean ok, String message) {
        if (!ok) throw new AssertionError(message);
    }

    private static final class Store implements Curation.Store {
        boolean liked;
        boolean failAdd;
        boolean failRemove;
        boolean advanced;
        int count;
        String lastSnapshot;
        @Override public boolean liked(String track) { return liked; }
        @Override public void save(String track, boolean value) { liked = value; }
        @Override public String lovedPlaylist(boolean create) { return LOVED; }
        @Override public Curation.Membership membership(String playlist, String track) {
            return new Curation.Membership(count, "snapshot");
        }
        @Override public void add(String playlist, String track) throws Exception {
            if (failAdd) throw new java.io.IOException("playlist unavailable");
            count++;
        }
        @Override public void remove(String playlist, String track, String snapshot) throws Exception {
            if (failRemove) throw new java.io.IOException("playlist unavailable");
            lastSnapshot = snapshot;
            count = 0;
        }
    }
}
