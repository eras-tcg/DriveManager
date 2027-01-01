package com.drive.drive_manager.simulator.room;

import com.drive.drive_manager.simulator.bot.BotMatch;
import com.drive.drive_manager.simulator.bot.BotPlayer;
import com.drive.drive_manager.simulator.bot.HeuristicBot;
import com.drive.drive_manager.simulator.bot.LookaheadBot;
import com.drive.drive_manager.simulator.engine.CardSet;
import com.drive.drive_manager.simulator.engine.CardSets;
import com.drive.drive_manager.simulator.engine.CardVersionsFixture;
import com.drive.drive_manager.simulator.engine.GameRandom;
import com.drive.drive_manager.simulator.replay.MatchReplay;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Map;
import java.util.function.Consumer;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

/**
 * Cards published while rooms are open: a game goes on with the ones it started with, and the room takes the latest between
 * games. The "published" ones here run no card at all, so anything looked up in them by mistake changes the game.
 */
@Tag("server")
class RoomCardsTest {

    private static final CardSet NONE = new CardSet(List.of());

    private final RoomService service = new RoomService();
    private CardSet cards;

    @BeforeEach
    void keepTheCards() {
        cards = CardSets.latest();
    }

    @AfterEach
    void leaveThemAsTheyWere() {
        CardSets.take(cards);
    }

    private GameRoom newRoom(long seed) {
        GameRoom room = service.createRoom("host");
        room.setRandom(new GameRandom(seed));
        act(room, "host", "JOIN_ROOM", Map.of("username", "Ana"));
        act(room, "guest", "JOIN_ROOM", Map.of("username", "Beto"));
        int[] ids = {0};
        BotMatch.seat(room.getPlayer("host"), "st2", ids);
        BotMatch.seat(room.getPlayer("guest"), "st4", ids);
        return room;
    }

    private GameStateUpdate act(GameRoom room, String userId, String type, Map<String, Object> payload) {
        return service.applyAction(room.getRoomId(), userId, BotPlayer.action(type, payload), false);
    }

    /** Both bots play the game out; what is done before each action. */
    private void play(GameRoom room, Consumer<Integer> before) {
        LookaheadBot ahead = new LookaheadBot();
        ahead.seed(7);
        Map<String, BotPlayer> bots = Map.of("host", ahead, "guest", new HeuristicBot());
        for (int i = 0; i < BotMatch.MAX_ACTIONS && room.getStatus() != GameRoom.RoomStatus.POST_GAME; i++) {
            before.accept(i);
            for (String seat : List.of("host", "guest")) {
                BotPlayer bot = bots.get(seat);
                // As the server's bots think: on a copy of the room
                GameRoom copy = RoomCopy.of(room, new GameRandom(i));
                GameAction action = CardSets.inRoom(copy, () -> bot.next(copy, seat));
                if (action == null) continue;
                GameStateUpdate update = service.applyAction(room.getRoomId(), seat, action, false);
                if (update != null && update.getError() != null) bot.refused(action, update.getError());
                else CardSets.inRoom(room, () -> {
                    bot.played(room, action);
                    return null;
                });
                break;
            }
        }
        assertThat(room.getStatus()).isEqualTo(GameRoom.RoomStatus.POST_GAME);
    }

    @Test
    void aGameInCourseEndsAsIfNothingHadBeenPublished() {
        GameRoom untouched = newRoom(5);
        play(untouched, i -> {});
        CardSets.take(NONE);
        GameRoom other = newRoom(5);
        play(other, i -> {});
        assertThat(MatchReplay.fingerprint(other)).as("without cards it is another game").isNotEqualTo(MatchReplay.fingerprint(untouched));
        CardSets.take(cards);

        GameRoom room = newRoom(5);
        play(room, i -> {
            if (room.getStatus() == GameRoom.RoomStatus.WAITING) return;
            CardSets.take(NONE);
            // A dropped connection and back
            if (i % 20 == 0) {
                service.registerSession("s" + i, room.getRoomId(), "host");
                service.handleSessionDisconnect("s" + i);
            }
        });
        assertThat(room.getCards().set).isSameAs(cards);
        assertThat(MatchReplay.fingerprint(room)).isEqualTo(MatchReplay.fingerprint(untouched));
    }

    @Test
    void thePreRoomTakesTheLatestAndDropsADeckTheyDoNotRun() {
        DeckLoader decks = mock(DeckLoader.class);
        when(decks.slots(any())).thenAnswer(call -> {
            CardSlot slot = new CardSlot();
            slot.setCardId("half");
            slot.setUnprogrammed(CardSets.current() == NONE ? "1 de 1 efectos propios" : null);
            return List.of(slot);
        });
        GameRoom room = service.createRoom("host");
        room.setStatus(GameRoom.RoomStatus.WAITING);
        PlayerState host = new PlayerState("host", "Ana");
        CardSlot card = new CardSlot();
        card.setCardId("half");
        host.setOriginalDeck(new java.util.ArrayList<>(List.of(card)));
        host.setDeckId("deck");
        host.setReady(true);
        room.getPlayers().put("host", host);

        RoomCards.inPreRoom(room, decks);
        assertThat(host.getDeckId()).as("the same cards: nothing changes").isEqualTo("deck");

        CardSets.take(NONE);
        room.setStatus(GameRoom.RoomStatus.IN_PROGRESS);
        RoomCards.inPreRoom(room, decks);
        assertThat(room.getCards().set).as("not in the middle of a game").isSameAs(cards);

        // A rematch with a deck the latest do not run stays with the cards it was played with
        RoomCards.forRematch(room, decks);
        assertThat(room.getCards().set).isSameAs(cards);

        room.setStatus(GameRoom.RoomStatus.WAITING);
        RoomCards.inPreRoom(room, decks);
        assertThat(room.getCards().set).isSameAs(NONE);
        assertThat(host.getDeckId()).isNull();
        assertThat(host.isReady()).isFalse();
    }

    @Test
    void restoringARoomTakesTheOthersCardsOrNone() {
        GameRoom target = newRoom(1);
        GameRoom source = newRoom(2);
        source.getCards().set = NONE;
        RoomCopy.restore(target, source, new GameRandom(1));
        assertThat(target.getCards().set).isSameAs(NONE);
        source.setCards(null);
        RoomCopy.restore(target, source, new GameRandom(1));
        assertThat(target.getCards()).isNull();
    }

    @Test
    void aRematchTakesTheLatest() {
        GameRoom room = newRoom(9);
        play(room, i -> {});
        CardSet published = CardVersionsFixture.sameCardsAgain();
        CardSets.take(published);
        room.setStatus(GameRoom.RoomStatus.POST_GAME);
        act(room, "host", "POST_GAME_CHOICE", Map.of("choice", "rematch"));
        assertThat(room.getCards().set).isSameAs(cards);
        act(room, "guest", "POST_GAME_CHOICE", Map.of("choice", "rematch"));
        assertThat(room.getStatus()).isNotEqualTo(GameRoom.RoomStatus.POST_GAME);
        assertThat(room.getCards().set).isSameAs(RoomCards.REMATCH_TAKES_NEW_CARDS ? published : cards);
    }
}
