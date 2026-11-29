package app.spicetify.extension.spotify.extensions;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.TimeUnit;

final class SpotifyStore implements Curation.Store {
    private static final String COLLECTION = "spotify.collection_esperanto.proto.CollectionService";
    private static final String PLAYLIST = "spotify.playlist_esperanto.proto.PlaylistService";
    private static final int PAGE_SIZE = 100;

    private List<Library.Item> library;

    static final class Playlist {
        final String uri;
        final String name;
        final String searchName;
        final String image;
        final int count;

        Playlist(String uri, String name, String image, int count) {
            this.uri = uri;
            this.name = name;
            this.searchName = PlaylistSearch.normalize(name);
            this.image = image;
            this.count = count;
        }
    }

    static SpotifyStore connect() throws Curation.Problem {
        if (!PlayerBridge.connected()) throw new Curation.Problem("Spotify is still connecting.");
        return new SpotifyStore();
    }

    @Override public boolean liked(String track) throws Exception {
        Wire.Writer request = new Wire.Writer();
        request.string(2, track);
        Wire.Reader response = new Wire.Reader(call(COLLECTION, "Contains", request));
        Boolean found = null;
        while (response.next()) {
            if (response.field() == 1) requireSuccess(response.message(), "Look up Liked Songs");
            else if (response.field() == 2) {
                if (response.type() == 0) found = response.varint() != 0;
                else {
                    byte[] packed = response.bytes();
                    if (packed.length == 1) found = packed[0] != 0;
                }
            } else response.skip();
        }
        if (found == null) throw new Curation.Problem("Spotify did not return the Like state.");
        return found;
    }

    @Override public void save(String track, boolean value) throws Exception {
        Wire.Writer item = new Wire.Writer();
        item.string(1, track);
        Wire.Writer request = new Wire.Writer();
        request.message(2, item);
        checkResponse(call(COLLECTION, value ? "Add" : "Remove", request), "Change Liked Songs");
    }

    @Override public String lovedPlaylist(boolean create) throws Exception {
        String found = null;
        for (Library.Item item : library()) {
            String uri = Curation.playlistContext(item.uri);
            if (uri == null || !"Loved Songs".equals(item.title)) continue;
            Page details = page(uri, 0, 1, null);
            if (!details.owned || !details.editable()) continue;
            if (found != null) throw new Curation.Problem("More than one owned playlist is named Loved Songs.");
            found = uri;
        }
        if (found == null && create) throw new Curation.Problem("Create a Loved Songs playlist in Your Library to use Love.");
        return found;
    }

    List<Playlist> editablePlaylists() throws Exception {
        List<Playlist> result = new ArrayList<>();
        for (Library.Item item : library()) {
            String uri = Curation.playlistContext(item.uri);
            if (uri == null || item.title == null) continue;
            try {
                Page details = page(uri, 0, 1, null);
                if (details.editable()) result.add(new Playlist(uri, item.title, item.image, details.length));
            } catch (IOException ignored) {
                // Unavailable playlists cannot be edited.
            }
        }
        return result;
    }

    private List<Library.Item> library() throws Exception {
        if (library != null) return library;
        android.content.Context context = Extensions.appContext();
        if (context == null) throw new Curation.Problem("Spotify is still connecting.");
        CompletableFuture<List<Library.Item>> items = new CompletableFuture<>();
        Library.fetch(context, new Library.Callback() {
            @Override public void loaded(List<Library.Item> values) { items.complete(values); }
            @Override public void failed(String reason) {
                items.completeExceptionally(new Curation.Problem("Your Library: " + reason));
            }
        });
        library = items.get(18, TimeUnit.SECONDS);
        return library;
    }

    @Override public Curation.Membership membership(String playlist, String track) throws Exception {
        List<String> rows = new ArrayList<>();
        for (int offset = 0; ; offset += PAGE_SIZE) {
            Page page = page(playlist, offset, PAGE_SIZE, track);
            if (!page.editable()) throw new Curation.Problem("You can only change a playlist you can edit.");
            if (page.loading) throw new Curation.Problem("Spotify is still loading that playlist.");
            rows.addAll(page.rows);
            if (page.items == 0 || offset + page.items >= page.length) break;
        }
        return new Curation.Membership(rows.size(), String.join("\n", rows));
    }

    @Override public void add(String playlist, String track) throws Exception {
        modify(playlist, "add", 7, Collections.singletonList(track));
    }

    @Override public void remove(String playlist, String track, String rows) throws Exception {
        if (rows == null || rows.isEmpty()) throw new Curation.Problem("No matching playlist entry.");
        modify(playlist, "remove", 8, java.util.Arrays.asList(rows.split("\n")));
    }

    void advance() throws Exception {
        byte[] response = call(Esperanto.CONTEXT_PLAYER, "SkipNext", Esperanto.skipNext());
        if (Esperanto.parseResult(response) != Esperanto.OK) {
            throw new Curation.Problem("Spotify refused to move to the next song.");
        }
    }

    private static void modify(String playlist, String operation, int field, List<String> values) throws Exception {
        Wire.Writer command = new Wire.Writer();
        command.string(1, operation);
        for (String value : values) command.string(field, value);
        Wire.Writer envelope = new Wire.Writer();
        envelope.string(1, playlist);
        envelope.message(2, command);
        checkResponse(call(PLAYLIST, "Modify", envelope), "Change playlist");
    }

    private static final class Page {
        boolean owned;
        Boolean allowsEdit;
        boolean loading;
        int length;
        int items;
        final List<String> rows = new ArrayList<>();

        boolean editable() { return allowsEdit == null ? owned : allowsEdit; }
    }

    private static Page page(String uri, int start, int length, String track) throws Exception {
        Wire.Writer range = new Wire.Writer();
        range.varint(1, start);
        range.varint(2, length);
        Wire.Writer query = new Wire.Writer();
        query.message(4, range);
        query.bool(8, true);

        Wire.Writer allows = new Wire.Writer();
        allows.bool(1, true);
        allows.bool(2, true);
        Wire.Writer playlist = new Wire.Writer();
        playlist.bool(19, true);
        playlist.message(35, allows);
        playlist.bool(49, true);
        Wire.Writer item = new Wire.Writer();
        item.bool(1, true);
        item.bool(9, true);
        Wire.Writer policy = new Wire.Writer();
        policy.message(1, playlist);
        policy.message(4, item);
        Wire.Writer request = new Wire.Writer();
        request.string(1, uri);
        request.message(2, query);
        request.message(3, policy);

        Page page = new Page();
        Wire.Reader response = new Wire.Reader(call(Esperanto.PLAYLIST, "Get", request));
        while (response.next()) {
            if (response.field() == 1) requireSuccess(response.message(), "Read playlist");
            else if (response.field() == 2) parsePage(response.message(), page, track);
            else response.skip();
        }
        return page;
    }

    private static void parsePage(Wire.Reader data, Page page, String track) throws IOException {
        while (data.next()) {
            if (data.field() == 1) {
                page.items++;
                Wire.Reader item = data.message();
                String uri = null, row = null;
                while (item.next()) {
                    if (item.field() == 18) uri = item.string();
                    else if (item.field() == 7) row = item.string();
                    else item.skip();
                }
                if (track != null && track.equals(uri)) {
                    if (row == null || row.isEmpty()) throw new Curation.Problem("Spotify did not identify the playlist entry.");
                    page.rows.add(row);
                }
            } else if (data.field() == 2) readPlaylist(data.message(), page);
            else if (data.field() == 4) page.length = (int) data.varint();
            else if (data.field() == 6) page.loading = data.varint() != 0;
            else data.skip();
        }
    }

    private static void readPlaylist(Wire.Reader playlist, Page page) throws IOException {
        while (playlist.next()) {
            if (playlist.field() != 1) {
                playlist.skip();
                continue;
            }
            Wire.Reader metadata = playlist.message();
            while (metadata.next()) {
                if (metadata.field() == 4) page.owned = metadata.varint() != 0;
                else if (metadata.field() == 18) {
                    Wire.Reader allows = metadata.message();
                    boolean insert = false, remove = false;
                    while (allows.next()) {
                        if (allows.field() == 1) insert = allows.varint() != 0;
                        else if (allows.field() == 2) remove = allows.varint() != 0;
                        else allows.skip();
                    }
                    page.allowsEdit = insert && remove;
                } else metadata.skip();
            }
        }
    }

    private static byte[] call(String service, String method, Wire.Writer request) throws Exception {
        return call(service, method, request.toByteArray());
    }

    private static byte[] call(String service, String method, byte[] request) throws Exception {
        CompletableFuture<byte[]> result = new CompletableFuture<>();
        PlayerBridge.call(service, method, request, new PlayerBridge.Result() {
            @Override public void done(byte[] body) { result.complete(body); }
            @Override public void failed(String reason) {
                result.completeExceptionally(new Curation.Problem(method + ": " + reason));
            }
        });
        try {
            return result.get(12, TimeUnit.SECONDS);
        } catch (java.util.concurrent.ExecutionException failure) {
            if (failure.getCause() instanceof IOException) throw (IOException) failure.getCause();
            throw failure;
        }
    }

    private static void checkResponse(byte[] body, String operation) throws IOException {
        Wire.Reader response = new Wire.Reader(body);
        while (response.next()) {
            if (response.field() == 1) {
                requireSuccess(response.message(), operation);
                return;
            }
            response.skip();
        }
        throw new Curation.Problem(operation + ": Spotify did not return a result.");
    }

    private static void requireSuccess(Wire.Reader status, String operation) throws IOException {
        while (status.next()) {
            if (status.field() == 1) {
                long code = status.varint();
                if (code != 0 && (code < 200 || code >= 300)) {
                    throw new Curation.Problem(operation + ": Spotify returned " + code + ".");
                }
            } else status.skip();
        }
    }

    private static String id(String uri) {
        return uri.substring(uri.lastIndexOf(':') + 1);
    }

    private static String token() throws Exception {
        CompletableFuture<String> token = new CompletableFuture<>();
        WebApi.token(new PlayerBridge.Result() {
            @Override public void done(byte[] body) {
                token.complete(new String(body, StandardCharsets.UTF_8));
            }

            @Override public void failed(String reason) {
                token.completeExceptionally(new IOException("Spotify session is unavailable."));
            }
        });
        return token.get(15, TimeUnit.SECONDS);
    }

    static String lyrics(String track) throws Exception {
        if (!Curation.isTrack(track)) throw new IllegalArgumentException("Invalid track.");
        return requestUrl(token(), "https://spclient.wg.spotify.com/color-lyrics/v2/track/" + id(track)
                + "?format=json&vocalRemoval=false");
    }


    private static String requestUrl(String token, String address) throws IOException {
        HttpURLConnection connection = (HttpURLConnection) new URL(address).openConnection();
        try {
            connection.setInstanceFollowRedirects(false);
            connection.setConnectTimeout(8000);
            connection.setReadTimeout(8000);
            connection.setRequestProperty("Authorization", "Bearer " + token);
            connection.setRequestProperty("Accept", "application/json");
            connection.setRequestProperty("App-Platform", "Android");
            int status = connection.getResponseCode();
            if (status < 200 || status >= 300) throw new HttpError(status);
            try (InputStream input = connection.getInputStream(); ByteArrayOutputStream output = new ByteArrayOutputStream()) {
                byte[] buffer = new byte[8192];
                int read;
                while ((read = input.read(buffer)) != -1) output.write(buffer, 0, read);
                return output.toString("UTF-8");
            }
        } finally {
            connection.disconnect();
        }
    }
    static final class HttpError extends IOException {
        final int status;

        HttpError(int status) {
            super("Spotify returned HTTP " + status + ".");
            this.status = status;
        }
    }
}
