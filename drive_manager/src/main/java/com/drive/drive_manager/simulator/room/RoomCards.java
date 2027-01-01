package com.drive.drive_manager.simulator.room;

import com.drive.drive_manager.dto.DeckList;
import com.drive.drive_manager.simulator.engine.CardSet;
import com.drive.drive_manager.simulator.engine.CardSets;
import com.drive.drive_manager.simulator.engine.CardsInUse;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * Which programmed cards a room plays with, when others are published while it is open. A game is played from its start to
 * its end with the same ones; between games the room takes the latest: in the pre-room and, if
 * {@link #REMATCH_TAKES_NEW_CARDS}, for a rematch.
 */
final class RoomCards {

    /** Whether a rematch is played with the cards published since the last game (else, with the last game's). */
    static final boolean REMATCH_TAKES_NEW_CARDS = true;

    private RoomCards() {}

    /** Runs `block` with the programmed cards the room plays with ({@link CardSets}). */
    static void inRoom(GameRoom room, Runnable block) {
        CardSets.inRoom(room, () -> {
            block.run();
            return null;
        });
    }

    static void open(GameRoom room) {
        room.setCards(new CardsInUse(CardSets.latest()));
    }

    /**
     * Before an action in the pre-room: the room takes the latest cards. A deck that can no longer be played (back to an
     * earlier version) is not chosen any more. Returns whether the bot lost its own.
     */
    static boolean inPreRoom(GameRoom room, DeckLoader decks) {
        if (room.isReplay() || room.getStatus() != GameRoom.RoomStatus.WAITING || upToDate(room)) return false;
        CardSet latest = CardSets.latest();
        Map<String, String> missing = missingIn(room, decks, latest);
        room.getCards().set = latest;
        boolean bot = false;
        for (PlayerState p : room.getPlayers().values()) {
            mark(p, missing);
            if (room.isEditor() || DeckChoice.unprogrammedIn(p.getOriginalDeck()) == null) continue;
            p.setDeckId(null);
            p.setDeckName(null);
            p.setDeckImage(null);
            p.setStarterCardId(null);
            p.setDeck(new ArrayList<>());
            p.setOriginalDeck(new ArrayList<>());
            p.setReady(false);
            bot |= com.drive.drive_manager.simulator.bot.BotSeat.BOT.equals(p.getUserId());
        }
        return bot;
    }

    /** Before a rematch (back to the pre-room, {@link #inPreRoom} does it): the latest cards, unless one of the decks could not be played with them (it starts right away). */
    static void forRematch(GameRoom room, DeckLoader decks) {
        if (!REMATCH_TAKES_NEW_CARDS || upToDate(room)) return;
        CardSet latest = CardSets.latest();
        Map<String, String> missing = missingIn(room, decks, latest);
        if (!room.isEditor() && !missing.isEmpty()) return;
        room.getCards().set = latest;
        room.getPlayers().values().forEach(p -> mark(p, missing));
    }

    private static boolean upToDate(GameRoom room) {
        return room.getCards() == null || room.getCards().set == CardSets.latest();
    }

    /** What those cards do not run of the room's decks, by drive card (none without decks to read: tests). */
    private static Map<String, String> missingIn(GameRoom room, DeckLoader decks, CardSet cards) {
        Map<String, String> missing = new HashMap<>();
        if (decks == null) return missing;
        Set<String> ids = new LinkedHashSet<>();
        for (PlayerState p : room.getPlayers().values()) for (CardSlot c : p.getOriginalDeck()) if (c.getCardId() != null) ids.add(c.getCardId());
        if (ids.isEmpty()) return missing;
        DeckList all = new DeckList();
        all.setCards(new ArrayList<>(ids));
        List<CardSlot> read = CardSets.with(cards, () -> decks.slots(all));
        for (CardSlot c : read) if (c.getUnprogrammed() != null) missing.put(c.getCardId(), c.getUnprogrammed());
        return missing;
    }

    private static void mark(PlayerState p, Map<String, String> missing) {
        p.getDeck().forEach(c -> c.setUnprogrammed(missing.get(c.getCardId())));
        p.getOriginalDeck().forEach(c -> c.setUnprogrammed(missing.get(c.getCardId())));
    }
}
