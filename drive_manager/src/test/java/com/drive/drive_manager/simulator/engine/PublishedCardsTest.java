package com.drive.drive_manager.simulator.engine;

import com.drive.drive_manager.simulator.engine.cards.CardBundle;
import com.sun.net.httpserver.HttpServer;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.io.OutputStream;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;

/** The published cards replace the image's only when newer, whole and made for this engine. */
@Tag("basic")
class PublishedCardsTest {

    private static final String SITE = "https://site.invalid/card-data";
    private static final String ENGINE = "0123456789abcdef";
    private static final String OWN = bundle("falis");
    private static final String NEW = bundle("damon");

    private final Map<String, String> site = new HashMap<>();
    private final List<String> asked = new ArrayList<>();

    private static String bundle(String card) {
        CardBundle.File file = CardBundle.files(CardFiles.bundle()).stream().filter(f -> f.getName().equals(card + ".json")).findFirst().orElseThrow();
        return "{\"format\":\"eras-card-bundle/1\",\"files\":[{\"path\":\"" + file.getPath() + "\",\"text\":"
                + tools.jackson.databind.json.JsonMapper.builder().build().writeValueAsString(file.getText()) + "}]}\n";
    }

    private void publish(long number, String engine, String bundle, String sha256) {
        String file = number + "-" + PublishedCards.idOf(bundle) + ".json";
        site.put(SITE + "/current.json", "{\"format\":\"eras-card-data/1\",\"number\":" + number + ",\"engine\":\"" + engine
                + "\",\"file\":\"" + file + "\",\"sha256\":\"" + sha256 + "\"}");
        site.put(SITE + "/" + file, bundle);
    }

    private PublishedCards.Cards choose(long ownNumber) {
        return PublishedCards.choose(OWN, ownNumber, new PublishedCards.Source(ENGINE, SITE, url -> {
            asked.add(url);
            if (!site.containsKey(url)) throw new IOException("404");
            return site.get(url);
        }));
    }

    private static List<String> names(PublishedCards.Cards cards) {
        return cards.definitions().stream().map(CardDefinition::name).toList();
    }

    @Test
    void newerOnesForThisEngineAreTaken() {
        publish(200, ENGINE, NEW, PublishedCards.sha256(NEW));
        PublishedCards.Cards cards = choose(100);
        assertThat(cards.published()).isTrue();
        assertThat(cards.number()).isEqualTo(200);
        assertThat(cards.id()).isEqualTo(PublishedCards.idOf(NEW));
        assertThat(names(cards)).containsExactly("damon");
    }

    @Test
    void theImagesOwnStayOtherwise() {
        // Older than the image's
        publish(100, ENGINE, NEW, PublishedCards.sha256(NEW));
        assertThat(names(choose(100))).containsExactly("falis");
        // For another engine
        publish(200, "ffffffffffffffff", NEW, PublishedCards.sha256(NEW));
        assertThat(names(choose(100))).containsExactly("falis");
        // Damaged on its way
        publish(200, ENGINE, NEW, PublishedCards.sha256(OWN));
        assertThat(names(choose(100))).containsExactly("falis");
        // With a piece the engine does not know
        String broken = NEW.replace("\\\"effects\\\"", "\\\"piezaNueva\\\"");
        assertThat(broken).isNotEqualTo(NEW);
        publish(200, ENGINE, broken, PublishedCards.sha256(broken));
        assertThat(names(choose(100))).containsExactly("falis");
        // Not a version (the site's page), and nothing published
        site.put(SITE + "/current.json", "<!doctype html>");
        assertThat(names(choose(100))).containsExactly("falis");
        site.clear();
        assertThat(choose(100).published()).isFalse();
    }

    @Test
    void theyAreDownloadedWholeAndAMissingFileLeavesTheImages() throws IOException {
        // Every card, accents and all, through a real download
        String all = CardFiles.bundle();
        publish(200, ENGINE, all, PublishedCards.sha256(all));
        HttpServer server = HttpServer.create(new InetSocketAddress(InetAddress.getLoopbackAddress(), 0), 0);
        server.createContext("/", exchange -> {
            String text = site.get("https://site.invalid" + exchange.getRequestURI().getPath());
            byte[] body = (text == null ? "AccessDenied" : text).getBytes(StandardCharsets.UTF_8);
            exchange.sendResponseHeaders(text == null ? 403 : 200, body.length);
            try (OutputStream out = exchange.getResponseBody()) {
                out.write(body);
            }
        });
        server.start();
        try {
            String url = "http://127.0.0.1:" + server.getAddress().getPort() + "/card-data";
            PublishedCards.Cards cards = PublishedCards.choose(OWN, 100, new PublishedCards.Source(ENGINE, url, PublishedCards::get));
            assertThat(cards.published()).isTrue();
            assertThat(cards.definitions()).hasSameSizeAs(CardFiles.load());
            site.clear();
            assertThat(PublishedCards.choose(OWN, 100, new PublishedCards.Source(ENGINE, url, PublishedCards::get)).published()).isFalse();
        } finally {
            server.stop(0);
        }
    }

    @Test
    void aFileThatStopsHalfwayDoesNotHoldTheStart() throws IOException {
        HttpServer server = HttpServer.create(new InetSocketAddress(InetAddress.getLoopbackAddress(), 0), 0);
        server.createContext("/", exchange -> {
            exchange.sendResponseHeaders(200, 0);
            exchange.getResponseBody().write('{');
            exchange.getResponseBody().flush();
        });
        server.start();
        try {
            String url = "http://127.0.0.1:" + server.getAddress().getPort() + "/current.json";
            org.junit.jupiter.api.Assertions.assertTimeoutPreemptively(java.time.Duration.ofSeconds(10), () ->
                    org.junit.jupiter.api.Assertions.assertThrows(IOException.class,
                            () -> PublishedCards.get(url, java.time.Duration.ofMillis(300))));
        } finally {
            server.stop(0);
        }
    }

    @Test
    void aLocalBuildNeverLooks() {
        publish(200, ENGINE, NEW, PublishedCards.sha256(NEW));
        assertThat(choose(0).published()).isFalse();
        assertThat(asked).isEmpty();
        assertThat(PublishedCards.number(null)).isZero();
        assertThat(PublishedCards.number("x")).isZero();
    }

    @Test
    void theLastLineBreakDoesNotChangeWhatTheyAre() {
        assertThat(PublishedCards.idOf(OWN)).isEqualTo(PublishedCards.idOf(OWN.stripTrailing()));
        assertThat(CardFiles.engineId()).matches("[0-9a-f]{16}");
    }
}
