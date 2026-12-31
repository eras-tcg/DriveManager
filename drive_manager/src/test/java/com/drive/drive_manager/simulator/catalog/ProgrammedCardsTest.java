package com.drive.drive_manager.simulator.catalog;

import com.drive.drive_manager.dto.Card;
import com.drive.drive_manager.dto.Effect;
import com.drive.drive_manager.repository.CardRepository;
import com.drive.drive_manager.simulator.room.DeckLoader;
import org.bson.Document;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.data.mongodb.core.MongoTemplate;
import org.springframework.mock.env.MockEnvironment;

import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

/** With the game apart, the catalog's warning comes from the game's engine, also while the game is off. */
@Tag("server")
class ProgrammedCardsTest {

    private final DeckLoader decks = mock(DeckLoader.class);
    private final CardRepository cards = mock(CardRepository.class);
    private final MongoTemplate mongo = mock(MongoTemplate.class);

    @BeforeEach
    void twoCards() {
        when(decks.unprogrammedCards()).thenReturn(Map.of("half", "1 de 2 efectos propios"));
        List<Card> metadata = List.of(card("done", 1), card("half", 2));
        when(cards.findAll()).thenReturn(metadata);
    }

    @Test
    void theWholeServerAsksItsOwnEngineAndKeepsNothing() {
        assertThat(as("todo").unprogrammed()).containsExactly(Map.entry("half", "1 de 2 efectos propios"));
        verifyNoInteractions(mongo);
    }

    @Test
    void whatTheGameLeavesIsWhatThePlatformSays() {
        as("juego").publish();
        ArgumentCaptor<Document> report = ArgumentCaptor.forClass(Document.class);
        verify(mongo).save(report.capture(), eq(ProgrammedCards.COLLECTION));
        when(mongo.findById(any(), eq(Document.class), anyString())).thenReturn(report.getValue());

        // Two cards made since: one with effects, one without
        List<Card> later = List.of(card("done", 1), card("half", 2), card("new", 3), card("plain", 0));
        when(cards.findAll()).thenReturn(later);

        assertThat(as("plataforma").unprogrammed()).containsOnly(Map.entry("half", "1 de 2 efectos propios"),
                Map.entry("new", "3 de 3 efectos propios"));
    }

    @Test
    void beforeTheGameEverRanApartThePlatformAsksItsOwnEngine() {
        assertThat(as("plataforma").unprogrammed()).containsKey("half");
        verify(mongo, never()).save(any(), anyString());
    }

    @Test
    void newCardsAreToldAtOnceAndOnlyOnce() {
        ProgrammedCards game = as("juego");
        game.changedTo("one");
        game.changedTo("one");
        verify(decks).forgetUnprogrammed();
        verify(mongo).save(any(), eq(ProgrammedCards.COLLECTION));
        // The whole server asks its own engine: nothing to keep, only to look again
        as("todo").changedTo("two");
        verify(decks, org.mockito.Mockito.times(2)).forgetUnprogrammed();
        verify(mongo).save(any(), eq(ProgrammedCards.COLLECTION));
    }

    private ProgrammedCards as(String role) {
        return new ProgrammedCards(decks, cards, mongo, new MockEnvironment().withProperty("eras.role", role));
    }

    private static Card card(String id, int effects) {
        Card card = mock(Card.class);
        when(card.getId()).thenReturn(id);
        when(card.getEffects()).thenReturn(java.util.Collections.nCopies(effects, new Effect()));
        return card;
    }
}
