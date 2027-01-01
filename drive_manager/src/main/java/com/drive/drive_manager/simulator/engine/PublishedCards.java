package com.drive.drive_manager.simulator.engine;

import com.drive.drive_manager.simulator.engine.cards.CardBundle;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

import java.io.IOException;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.time.Duration;
import java.util.Comparator;
import java.util.HexFormat;
import java.util.List;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;
import java.util.regex.Pattern;

/**
 * The cards this server runs: the published ones ({@code <site>/card-data/current.json}, made by the workflow
 * "Publicar cartas") when they are newer than the image's own and made for this very engine, else the image's own.
 * Chosen the first time they are asked for; the ones published while the server is on are taken by {@link CardVersions}.
 * Anything wrong with the published ones (unreachable, damaged, for another engine, a broken card) leaves the image's.
 * An image without a number ({@code ERAS_CARDS_NUMBER}: only CI sets it) never looks: a local server runs its own cards.
 */
public final class PublishedCards {

    private static final Logger log = LoggerFactory.getLogger(PublishedCards.class);
    private static final JsonMapper JSON = JsonMapper.builder().build();

    static final String FORMAT = "eras-card-data/1";
    static final String DEFAULT_URL = "https://www.erastcg.com/card-data";
    private static final Pattern FILE = Pattern.compile("[0-9]+-[0-9a-f]{16}\\.json");
    private static final Duration TIMEOUT = Duration.ofSeconds(8);

    /**
     * @param bundle      the card bundle's text
     * @param definitions its cards, read
     * @param number      which came later: the greater one (0: a local build)
     * @param id          what the cards are ({@link #idOf}): the same id, the same cards
     * @param published   taken from the site rather than from the image
     */
    public record Cards(String bundle, List<CardDefinition> definitions, long number, String id, boolean published) {
    }

    /** Reads an address as text. */
    interface Fetch {
        String text(String url) throws IOException, InterruptedException;
    }

    /** The address has no such file (the site answers 403 or 404). */
    static final class Missing extends IOException {
        Missing(String message) {
            super(message);
        }
    }

    /** Where the published cards are and the engine they must be made for. */
    record Source(String engine, String url, Fetch fetch) {
    }

    private static final class Holder {
        private static final Source SOURCE = new Source(CardFiles.engineId(), url(System.getenv("CARD_DATA_URL")), PublishedCards::get);
        private static final Cards AT_START = choose(CardFiles.bundle(), number(System.getenv("ERAS_CARDS_NUMBER")), SOURCE);
    }

    private PublishedCards() {
    }

    /** The cards this server started with ({@link CardVersions}: the ones it has now). */
    static Cards inUse() {
        return Holder.AT_START;
    }

    /** The image's own cards. */
    static Cards image() {
        String bundle = CardFiles.bundle();
        return new Cards(bundle, CardBundle.read(bundle), number(System.getenv("ERAS_CARDS_NUMBER")), idOf(bundle), false);
    }

    static Source process() {
        return Holder.SOURCE;
    }

    static Cards choose(String ownBundle, long ownNumber, Source source) {
        if (ownNumber > 0) {
            try {
                Cards published = published(source, ownNumber);
                if (published != null) {
                    // A card twice would stop the engine: found here, the image's are used
                    new CardSet(published.definitions());
                    return published;
                }
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
            } catch (IOException | RuntimeException e) {
                log.warn("No se pudieron tomar las cartas publicadas; se usan las de la imagen: {}", e.toString());
            }
        }
        return new Cards(ownBundle, CardBundle.read(ownBundle), ownNumber, idOf(ownBundle), false);
    }

    /** The published cards, or null when they are not later than {@code than} or are for another engine. */
    static Cards published(Source source, long than) throws IOException, InterruptedException {
        return read(source, "current.json", than);
    }

    /** The cards published with that number, or null when they are for another engine. */
    static Cards version(Source source, long number) throws IOException, InterruptedException {
        return read(source, number + ".version.json", number - 1);
    }

    private static Cards read(Source source, String version, long than) throws IOException, InterruptedException {
        JsonNode current = JSON.readTree(source.fetch().text(source.url() + "/" + version));
        if (!FORMAT.equals(current.path("format").asString(""))) throw new IOException(version + " no es una versión de cartas");
        long number = current.path("number").asLong(0);
        if (number <= than) return null;
        if (!source.engine().equals(current.path("engine").asString(""))) {
            log.debug("Las cartas publicadas {} son para otro motor", number);
            return null;
        }
        String file = current.path("file").asString("");
        if (!FILE.matcher(file).matches()) throw new IOException(version + " nombra un archivo no válido");
        String bundle = source.fetch().text(source.url() + "/" + file);
        if (!sha256(bundle).equals(current.path("sha256").asString(""))) throw new IOException(file + " llegó dañado");
        return new Cards(bundle, CardBundle.read(bundle), number, idOf(bundle), true);
    }

    /** The card files of a bundle summed up, in a stable order: what tells the rules of the kept games apart (their "rulesVersion"). */
    static String rulesOf(String bundle) {
        try {
            MessageDigest sum = MessageDigest.getInstance("SHA-256");
            CardBundle.files(bundle).stream().sorted(Comparator.comparing(CardBundle.File::getName))
                    .forEach(f -> sum.update(f.getText().getBytes(StandardCharsets.UTF_8)));
            return HexFormat.of().formatHex(sum.digest()).substring(0, 16);
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException(e);
        }
    }

    /** What a bundle's cards are, in 16 characters: its text's SHA-256 (the last line break left out), as the site computes it. */
    static String idOf(String bundle) {
        return sha256(bundle).substring(0, 16);
    }

    static String sha256(String bundle) {
        try {
            byte[] sum = MessageDigest.getInstance("SHA-256").digest(bundle.stripTrailing().getBytes(StandardCharsets.UTF_8));
            return HexFormat.of().formatHex(sum);
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException(e);
        }
    }

    static long number(String value) {
        try {
            return value == null || value.isBlank() ? 0 : Long.parseLong(value.trim());
        } catch (NumberFormatException e) {
            return 0;
        }
    }

    static String url(String value) {
        return value == null || value.isBlank() ? DEFAULT_URL : value.trim().replaceAll("/+$", "");
    }

    static String get(String url) throws IOException, InterruptedException {
        return get(url, TIMEOUT);
    }

    /** The whole file within `timeout`: a request's own timeout ends with the headers, and a body cut halfway would hold the start. */
    static String get(String url, Duration timeout) throws IOException, InterruptedException {
        HttpClient http = HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(4)).followRedirects(HttpClient.Redirect.NORMAL).build();
        try {
            HttpResponse<String> response = http.sendAsync(HttpRequest.newBuilder(URI.create(url)).build(),
                    HttpResponse.BodyHandlers.ofString(StandardCharsets.UTF_8)).get(timeout.toMillis(), TimeUnit.MILLISECONDS);
            if (response.statusCode() == 403 || response.statusCode() == 404) throw new Missing(url + ": " + response.statusCode());
            if (response.statusCode() != 200) throw new IOException(url + ": " + response.statusCode());
            return response.body();
        } catch (TimeoutException e) {
            throw new IOException(url + ": no llegó completo en " + timeout.toMillis() + " ms", e);
        } catch (ExecutionException e) {
            throw new IOException(url + ": " + e.getCause(), e);
        } finally {
            http.shutdownNow();
        }
    }
}
