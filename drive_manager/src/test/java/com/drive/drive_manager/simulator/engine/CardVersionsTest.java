package com.drive.drive_manager.simulator.engine;

import com.drive.drive_manager.simulator.engine.cards.CardBundle;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/** Cards published while the server is on: taken when they are later, whole and for this engine; earlier ones are brought back. */
@Tag("basic")
class CardVersionsTest {

    private static final String SITE = "https://site.invalid/card-data";
    private static final String ENGINE = "0123456789abcdef";
    private static final String OWN = bundle("falis");
    private static final String NEW = bundle("damon");

    private final Map<String, String> site = new HashMap<>();
    private final List<String> asked = new ArrayList<>();
    private boolean down;
    private PublishedCards.Cards image;
    private CardSet before;

    @BeforeEach
    void keepTheCards() {
        before = CardSets.latest();
    }

    @AfterEach
    void leaveThemAsTheyWere() {
        CardSets.take(before);
    }

    private static String bundle(String card) {
        CardBundle.File file = CardBundle.files(CardFiles.bundle()).stream().filter(f -> f.getName().equals(card + ".json")).findFirst().orElseThrow();
        return "{\"format\":\"eras-card-bundle/1\",\"files\":[{\"path\":\"" + file.getPath() + "\",\"text\":"
                + tools.jackson.databind.json.JsonMapper.builder().build().writeValueAsString(file.getText()) + "}]}\n";
    }

    private void publish(long number, String engine, String bundle, String sha256) {
        String file = number + "-" + PublishedCards.idOf(bundle) + ".json";
        String version = "{\"format\":\"eras-card-data/1\",\"number\":" + number + ",\"engine\":\"" + engine
                + "\",\"file\":\"" + file + "\",\"sha256\":\"" + sha256 + "\"}";
        site.put(SITE + "/current.json", version);
        site.put(SITE + "/" + number + ".version.json", version);
        site.put(SITE + "/" + file, bundle);
    }

    private void publish(long number, String bundle) {
        publish(number, ENGINE, bundle, PublishedCards.sha256(bundle));
    }

    private CardVersions server(long number) {
        List<CardDefinition> cards = CardBundle.read(OWN);
        CardSet set = new CardSet(cards);
        CardSets.take(set);
        return new CardVersions(new PublishedCards.Cards(OWN, cards, number, PublishedCards.idOf(OWN), false), set,
                new PublishedCards.Source(ENGINE, SITE, url -> {
                    asked.add(url);
                    if (down) throw new IOException("down");
                    if (!site.containsKey(url)) throw new PublishedCards.Missing(url);
                    return site.get(url);
                }), image);
    }

    @Test
    void laterOnesAreTakenOnceAndGoingBackToo() {
        CardVersions versions = server(100);
        assertThat(versions.refresh()).isFalse();
        publish(200, NEW);
        assertThat(versions.refresh()).isTrue();
        assertThat(versions.latest().number()).isEqualTo(200);
        assertThat(CardSets.latest()).isSameAs(versions.latest().cards());
        assertThat(CardEffects.programmedNames()).containsExactly("damon");
        assertThat(versions.refresh()).isFalse();
        // The way back: the earlier cards under a later number
        publish(300, OWN);
        assertThat(versions.refresh()).isTrue();
        assertThat(CardEffects.programmedNames()).containsExactly("falis");
    }

    @Test
    void anythingWrongChangesNothing() {
        CardVersions versions = server(100);
        CardVersions.Version own = versions.latest();
        publish(200, ENGINE, NEW, PublishedCards.sha256(OWN));
        assertThat(versions.refresh()).as("damaged").isFalse();
        publish(200, "ffffffffffffffff", NEW, PublishedCards.sha256(NEW));
        assertThat(versions.refresh()).as("another engine").isFalse();
        publish(200, NEW.replace("\\\"effects\\\"", "\\\"piezaNueva\\\""));
        assertThat(versions.refresh()).as("an unknown piece").isFalse();
        String twice = NEW.replace("]}\n", "," + NEW.substring(NEW.indexOf("{\"path\""), NEW.lastIndexOf("]}")).replace("damon.json", "otro.json") + "]}\n");
        assertThat(CardBundle.files(twice)).hasSize(2);
        publish(200, twice);
        assertThat(versions.refresh()).as("the same card twice").isFalse();
        down = true;
        assertThat(versions.refresh()).as("no answer").isFalse();
        assertThat(versions.latest()).isSameAs(own);
        assertThat(CardSets.latest()).isSameAs(own.cards());
        // And the next good one is taken
        down = false;
        publish(201, NEW);
        assertThat(versions.refresh()).isTrue();
    }

    @Test
    void aLocalServerNeverLooks() throws Exception {
        CardVersions versions = server(0);
        publish(200, NEW);
        assertThat(versions.refresh()).isFalse();
        assertThat(versions.of(200, PublishedCards.idOf(NEW))).isNull();
        assertThat(asked).isEmpty();
    }

    @Test
    void anEarlierVersionIsBroughtBackToPlayItsGamesAndKept() throws Exception {
        publish(150, NEW);
        publish(200, OWN);
        CardVersions versions = server(200);
        String id = PublishedCards.idOf(NEW);
        CardVersions.Version earlier = versions.of(150, id);
        assertThat(CardSets.with(earlier.cards(), CardEffects::programmedNames)).containsExactly("damon");
        assertThat(CardEffects.programmedNames()).containsExactly("falis");
        asked.clear();
        assertThat(versions.of(150, id)).isSameAs(earlier);
        assertThat(asked).isEmpty();
        // Another id under that number, a number never published, one not here yet
        assertThat(versions.of(150, "ffffffffffffffff")).isNull();
        assertThat(versions.of(120, "ffffffffffffffff")).isNull();
        assertThat(versions.of(999, "ffffffffffffffff")).isNull();
        // The site does not answer: later, it is not that they do not exist
        down = true;
        assertThatThrownBy(() -> versions.of(120, "ffffffffffffffff")).isInstanceOf(CardVersions.NotNow.class);
    }

    @Test
    void theImagesOwnAreKnownAlsoWhenTheServerStartedWithPublishedOnes() throws Exception {
        image = new PublishedCards.Cards(NEW, CardBundle.read(NEW), 100, PublishedCards.idOf(NEW), false);
        CardVersions versions = server(200);
        assertThat(CardSets.with(versions.of(100, image.id()).cards(), CardEffects::programmedNames)).containsExactly("damon");
        assertThat(asked).isEmpty();
    }

    @Test
    void manyGamesWithLaterCardsLookOnce() {
        CardVersions versions = server(100);
        for (int i = 0; i < 5; i++) versions.refreshForGame();
        assertThat(asked).hasSize(1);
    }
}
