package com.drive.drive_manager.simulator.room;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Tag;

import java.util.HashMap;
import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;

/** The pre-room: both players confirm their deck, starter and who goes first, then the game starts at the mulligan. */
@Tag("server")
class PreRoomTest {

    private final RoomService service = new RoomService();
    private GameRoom room;
    private int ids;

    @BeforeEach
    void setUp() {
        room = service.createRoom();
        for (String id : List.of("host", "guest")) {
            service.applyAction(room.getRoomId(), id, action("JOIN_ROOM", Map.of("username", id)));
            PlayerState p = room.getPlayer(id);
            p.setDeckId("deck-" + id);
            for (int i = 0; i < 10; i++) p.getDeck().add(card("plain", false));
            p.getDeck().add(card("starter-a", true));
            p.getDeck().add(card("starter-b", true));
            p.setStarterCardId("starter-a");
        }
    }

    @Test
    void withSeveralIniciadoresEachChoosesTheirStarterInTheGameThenTheMulligan() {
        assertThat(service.applyAction(room.getRoomId(), "guest", action("SET_FIRST_PLAYER", Map.of("choice", "guest"))).getError())
                .contains("dueño");
        service.applyAction(room.getRoomId(), "host", action("SET_FIRST_PLAYER", Map.of("choice", "guest")));
        service.applyAction(room.getRoomId(), "host", action("SET_READY", Map.of("ready", true)));
        assertThat(room.getStatus()).isEqualTo(GameRoom.RoomStatus.WAITING);
        service.applyAction(room.getRoomId(), "guest", action("SET_READY", Map.of("ready", true)));

        // In the game, before the mulligan: both decks have two Iniciadores
        assertThat(room.getStatus()).isEqualTo(GameRoom.RoomStatus.SELECTING_STARTER);
        assertThat(room.getCurrentTurnUserId()).isEqualTo("guest");
        assertThat(room.getPlayer("host").getStarterAside()).isNull();
        assertThat(service.applyAction(room.getRoomId(), "host", action("SELECT_STARTER", Map.of("cardId", "plain"))).getError())
                .isNotNull();
        assertThat(service.applyAction(room.getRoomId(), "host", action("SELECT_STARTER", Map.of("cardId", "starter-b"))).getError()).isNull();
        // The host's choice is out of the guest's sight until both chose (rule 3.0.2: revealed together)
        assertThat(StateMask.forViewer(GameStateUpdate.from(room, "X", "host"), "guest", false).getPlayers().get("host").getStarterAside())
                .isNull();
        assertThat(service.applyAction(room.getRoomId(), "host", action("SELECT_STARTER", Map.of("cardId", "starter-a"))).getError())
                .contains("Ya elegiste");
        service.applyAction(room.getRoomId(), "guest", action("SELECT_STARTER", Map.of("cardId", "starter-a")));

        assertThat(room.getStatus()).isEqualTo(GameRoom.RoomStatus.MULLIGAN);
        // Rule 3.0.2: each starter set aside and revealed, out of the table and out of the deck
        assertThat(room.getPlayer("host").getField()).isEmpty();
        assertThat(room.getPlayer("guest").getField()).isEmpty();
        assertThat(room.getPlayer("host").getStarterAside().getCardId()).isEqualTo("starter-b");
        assertThat(room.getPlayer("guest").getStarterAside().getCardId()).isEqualTo("starter-a");
        assertThat(room.getPlayer("host").getDeck()).extracting(CardSlot::getCardId).doesNotContain("starter-b").contains("starter-a");
        assertThat(StateMask.forViewer(GameStateUpdate.from(room, "X", "guest"), "guest", false).getPlayers().get("host").getStarterAside()
                .getCardId()).isEqualTo("starter-b");
    }

    @Test
    void aDeckWithOneIniciadorSetsItAsideByItselfAndTheGameGoesStraightToTheMulligan() {
        for (PlayerState p : room.getPlayers().values()) p.getDeck().removeIf(c -> "starter-b".equals(c.getCardId()));
        service.applyAction(room.getRoomId(), "host", action("SET_READY", Map.of("ready", true)));
        service.applyAction(room.getRoomId(), "guest", action("SET_READY", Map.of("ready", true)));
        assertThat(room.getStatus()).isEqualTo(GameRoom.RoomStatus.MULLIGAN);
        assertThat(room.getPlayer("host").getStarterAside().getCardId()).isEqualTo("starter-a");
        assertThat(room.getPlayer("guest").getStarterAside().getCardId()).isEqualTo("starter-a");
    }

    @Test
    void theStartersStayAsideAndInSightOfBothUntilBothKeepTheirHandThenJoinTheHands() {
        service.applyAction(room.getRoomId(), "host", action("SET_READY", Map.of("ready", true)));
        service.applyAction(room.getRoomId(), "guest", action("SET_READY", Map.of("ready", true)));
        service.applyAction(room.getRoomId(), "host", action("SELECT_STARTER", Map.of("cardId", "starter-a")));
        service.applyAction(room.getRoomId(), "guest", action("SELECT_STARTER", Map.of("cardId", "starter-a")));
        String hostStarter = room.getPlayer("host").getStarterAside().getInstanceId();

        // Each sees the other's starter while choosing
        CardSlot seenByGuest = StateMask.forViewer(GameStateUpdate.from(room, "X", "guest"), "guest", false)
                .getPlayers().get("host").getStarterAside();
        assertThat(seenByGuest.getCardId()).isEqualTo("starter-a");
        assertThat(seenByGuest.isFaceDown()).isFalse();

        service.applyAction(room.getRoomId(), "host", action("CONFIRM_MULLIGAN", Map.of("toBottom", List.of())));
        // The host kept their hand: their starter waits for the guest's
        assertThat(room.getPlayer("host").getHand()).hasSize(5);
        assertThat(room.getPlayer("host").getStarterAside().getInstanceId()).isEqualTo(hostStarter);

        service.applyAction(room.getRoomId(), "guest", action("CONFIRM_MULLIGAN", Map.of("toBottom", List.of())));
        assertThat(room.getStatus()).isEqualTo(GameRoom.RoomStatus.IN_PROGRESS);
        for (String id : List.of("host", "guest")) {
            PlayerState p = room.getPlayer(id);
            assertThat(p.getStarterAside()).isNull();
            assertThat(p.getField()).isEmpty();
            assertThat(p.getHand()).hasSize(6);
            // Rule 3.0.6: the starter at the end of the hand, off the table
            CardSlot last = p.getHand().get(5);
            assertThat(last.getCardId()).isEqualTo("starter-a");
            assertThat(last.getX()).isNull();
        }
        assertThat(room.getPlayer("host").getHand().get(5).getInstanceId()).isEqualTo(hostStarter);
    }

    @Test
    void changingTheFirstPlayerAsksBothToConfirmAgain() {
        service.applyAction(room.getRoomId(), "guest", action("SET_READY", Map.of("ready", true)));
        service.applyAction(room.getRoomId(), "host", action("SET_FIRST_PLAYER", Map.of("choice", "host")));
        assertThat(room.getPlayer("guest").isReady()).isFalse();
        assertThat(room.getStatus()).isEqualTo(GameRoom.RoomStatus.WAITING);
    }

    @Test
    void anEmptyRoomIsKeptSoAReloadFindsIt() {
        service.handleSessionDisconnect("none");
        service.registerSession("s1", room.getRoomId(), "host");
        service.registerSession("s2", room.getRoomId(), "guest");
        room.getPlayers().values().forEach(p -> p.setConnected(true));
        service.handleSessionDisconnect("s1");
        service.handleSessionDisconnect("s2");
        assertThat(service.getRoom(room.getRoomId())).isNotNull();
        assertThat(service.openRooms()).extracting(GameRoom::getRoomId).contains(room.getRoomId());
    }

    @Test
    void theCreatorOwnsTheRoomEvenIfSomeoneElseEntersFirst() {
        GameRoom other = service.createRoom("creator");
        service.applyAction(other.getRoomId(), "guest", action("JOIN_ROOM", Map.of("username", "guest")));
        service.applyAction(other.getRoomId(), "creator", action("JOIN_ROOM", Map.of("username", "creator")));
        assertThat(other.getHostId()).isEqualTo("creator");
    }

    @Test
    void aCreatorWhoNeverEntersLosesTheRoomToThePlayerWaitingInIt() {
        GameRoom other = service.createRoom("creator");
        service.applyAction(other.getRoomId(), "guest", action("JOIN_ROOM", Map.of("username", "guest")));
        long created = other.getCreatedAt().toEpochMilli();
        assertThat(service.members.checkOwner(other, created + 1_000)).isNull();
        assertThat(service.members.checkOwner(other, created + 20_000).getEvent()).isEqualTo("OWNER_CHANGED");
        assertThat(other.getHostId()).isEqualTo("guest");
    }

    @Test
    void whenTheOwnerLeavesTheOtherPlayerOwnsTheRoomAndWhenNobodyIsLeftItCloses() {
        assertThat(room.getHostId()).isEqualTo("host");
        assertThat(service.applyAction(room.getRoomId(), "host", action("LEAVE_ROOM", Map.of())).getError()).isNull();
        assertThat(room.getPlayers()).containsOnlyKeys("guest");
        assertThat(room.getHostId()).isEqualTo("guest");
        assertThat(service.getRoom(room.getRoomId())).isNotNull();

        assertThat(service.applyAction(room.getRoomId(), "guest", action("LEAVE_ROOM", Map.of())).getEvent()).isEqualTo("ROOM_CLOSED");
        assertThat(service.getRoom(room.getRoomId())).isNull();
    }

    @Test
    void anOwnerWhoLosesTheConnectionKeepsTheRoomForAWhileThenItPassesOn() {
        service.registerSession("s1", room.getRoomId(), "host");
        room.getPlayers().values().forEach(p -> p.setConnected(true));
        service.handleSessionDisconnect("s1");
        long now = System.currentTimeMillis();
        // A reload comes back in time: still the owner
        assertThat(service.members.checkOwner(room, now)).isNull();
        assertThat(room.getHostId()).isEqualTo("host");
        // Gone for longer: the connected player owns it
        assertThat(service.members.checkOwner(room, now + 20_000).getEvent()).isEqualTo("OWNER_CHANGED");
        assertThat(room.getHostId()).isEqualTo("guest");
    }

    @Test
    void theOwnerCanTakeOutAPlayerAndInAGameOnlyOneWhoIsDisconnected() {
        assertThat(service.applyAction(room.getRoomId(), "guest", action("KICK_PLAYER", Map.of("userId", "host"))).getError()).contains("dueño");

        room.setStatus(GameRoom.RoomStatus.IN_PROGRESS);
        room.getPlayers().values().forEach(p -> p.setConnected(true));
        assertThat(service.applyAction(room.getRoomId(), "host", action("KICK_PLAYER", Map.of("userId", "guest"))).getError()).contains("desconectado");

        room.getPlayer("guest").setConnected(false);
        GameStateUpdate kicked = service.applyAction(room.getRoomId(), "host", action("KICK_PLAYER", Map.of("userId", "guest")));
        assertThat(kicked.getError()).isNull();
        assertThat(kicked.getSubjectUserId()).isEqualTo("guest");
        assertThat(room.getPlayers()).containsOnlyKeys("host");
        // The rival left the game: the owner wins it
        assertThat(room.getStatus()).isEqualTo(GameRoom.RoomStatus.POST_GAME);
        assertThat(room.getWinnerId()).isEqualTo("host");
    }

    @Test
    void leavingAnOnlineGameLosesItRightAwayAndTheOneWhoStaysWaitsAloneInThePreRoomAfter() {
        room.setStatus(GameRoom.RoomStatus.IN_PROGRESS);
        GameStateUpdate left = service.applyAction(room.getRoomId(), "guest", action("LEAVE_ROOM", Map.of()));

        assertThat(left.getError()).isNull();
        assertThat(room.getStatus()).isEqualTo(GameRoom.RoomStatus.POST_GAME);
        assertThat(room.getWinnerId()).isEqualTo("host");
        assertThat(room.getEndReason()).isEqualTo("abandon");
        assertThat(room.getEventLog()).anyMatch(l -> l.getText().equals("guest abandonó la partida"));
        // Alone, no rematch: the post-game goes back to the pre-room to wait for another rival (no saved deck to reload here)
        room.getPlayer("host").setDeckId(null);
        service.applyAction(room.getRoomId(), "host", action("POST_GAME_CHOICE", Map.of("choice", "rematch")));
        assertThat(room.getStatus()).isEqualTo(GameRoom.RoomStatus.WAITING);
    }

    @Test
    void aPlayerDisconnectedAWhileDuringAnOnlineGameHasLeftItButAReloadDoesNot() {
        room.setStatus(GameRoom.RoomStatus.IN_PROGRESS);
        room.getPlayers().values().forEach(p -> p.setConnected(true));
        PlayerState guest = room.getPlayer("guest");
        guest.setConnected(false);
        long now = System.currentTimeMillis();
        guest.setDisconnectedAt(now);

        assertThat(service.members.checkAbandoned(room, now + 5_000)).isNull();
        assertThat(room.getStatus()).isEqualTo(GameRoom.RoomStatus.IN_PROGRESS);

        GameStateUpdate gone = service.members.checkAbandoned(room, now + 25_000);
        assertThat(gone.getEvent()).isEqualTo("PLAYER_LEFT");
        assertThat(room.getStatus()).isEqualTo(GameRoom.RoomStatus.POST_GAME);
        assertThat(room.getWinnerId()).isEqualTo("host");
    }

    @Test
    void inThePreRoomTheOwnerCanTakeOutAConnectedPlayer() {
        room.getPlayers().values().forEach(p -> p.setConnected(true));
        assertThat(service.applyAction(room.getRoomId(), "host", action("KICK_PLAYER", Map.of("userId", "guest"))).getError()).isNull();
        assertThat(room.getPlayers()).containsOnlyKeys("host");
    }

    @Test
    void aTestRoomIsPlayedAloneOnBothSidesAndNobodyElseEnters() {
        GameRoom test = service.createRoom("owner", RoomOptions.TEST);
        String id = test.getRoomId();
        assertThat(service.openRooms()).extracting(GameRoom::getRoomId).doesNotContain(id);
        assertThat(service.applyAction(id, "owner", action("JOIN_ROOM", Map.of("username", "owner"))).getError()).isNull();
        assertThat(service.applyAction(id, "intruder", action("JOIN_ROOM", Map.of("username", "intruder"))).getError()).contains("prueba");
        assertThat(test.getPlayers()).containsOnlyKeys("owner", RoomService.EDITOR_RIVAL);

        // Both decks are set by the owner (the rival's with actAs); one confirmation starts it
        for (String side : List.of("owner", RoomService.EDITOR_RIVAL)) {
            PlayerState p = test.getPlayer(side);
            p.setDeckId("deck");
            for (int i = 0; i < 10; i++) p.getDeck().add(card("plain", false));
            p.getDeck().add(card("starter-a", true));
            p.setStarterCardId("starter-a");
        }
        assertThat(service.applyAction(id, "owner", action("SET_READY", Map.of("ready", true))).getEvent()).isEqualTo("START_GAME");
        assertThat(test.getStatus()).isEqualTo(GameRoom.RoomStatus.MULLIGAN);

        // A test card in the rival's field, made as the rival
        GameStateUpdate dummy = service.applyAction(id, "owner", action("CREATE_DUMMY", Map.of(
                "actAs", RoomService.EDITOR_RIVAL, "zone", "field", "cardName", "Mihel", "cardType", "creature", "strength", 2, "level", 1,
                "classes", List.of("ente"))));
        assertThat(dummy.getError()).isNull();
        CardSlot made = test.getPlayer(RoomService.EDITOR_RIVAL).getField().get(test.getPlayer(RoomService.EDITOR_RIVAL).getField().size() - 1);
        assertThat(made.getCardName()).isEqualTo("Mihel");
        assertThat(made.getStrength()).isEqualTo(2);
        assertThat(made.getClasses()).containsExactly("ente");
        assertThat(made.isFaceDown()).isFalse();

        // After the game, "Cambiar mazo" goes back to the pre-room at once: the owner decides for both sides
        test.setStatus(GameRoom.RoomStatus.POST_GAME);
        // (no deck store in these tests: the decks are not reloaded)
        test.getPlayers().values().forEach(p -> p.setDeckId(null));
        assertThat(service.applyAction(id, "owner", action("POST_GAME_CHOICE", Map.of("choice", "change_deck"))).getError()).isNull();
        assertThat(test.getStatus()).isEqualTo(GameRoom.RoomStatus.WAITING);

        // The owner leaving closes it
        assertThat(service.applyAction(id, "owner", action("LEAVE_ROOM", Map.of("actAs", RoomService.EDITOR_RIVAL))).getEvent()).isEqualTo("ROOM_CLOSED");
        assertThat(service.getRoom(id)).isNull();
    }

    @Test
    void aTestRoomMovesAWholeDeckAtOnceAndSurvivesAReconnectedSocket() {
        GameRoom test = service.createRoom("owner", RoomOptions.TEST);
        String id = test.getRoomId();
        service.applyAction(id, "owner", action("JOIN_ROOM", Map.of("username", "owner")));
        for (String side : List.of("owner", RoomService.EDITOR_RIVAL)) {
            PlayerState p = test.getPlayer(side);
            p.setDeckId("deck");
            for (int i = 0; i < 30; i++) p.getDeck().add(card("plain", false));
            p.getDeck().add(card("starter-a", true));
            p.setStarterCardId("starter-a");
        }
        // Playing the rival's side (choosing its deck), the owner still picks who goes first
        assertThat(service.applyAction(id, "owner", action("SET_FIRST_PLAYER", Map.of("actAs", RoomService.EDITOR_RIVAL, "choice", RoomService.EDITOR_RIVAL))).getError()).isNull();
        assertThat(test.getFirstChoice()).isEqualTo(RoomService.EDITOR_RIVAL);
        service.applyAction(id, "owner", action("SET_READY", Map.of("ready", true)));
        PlayerState owner = test.getPlayer("owner");
        List<String> deck = owner.getDeck().stream().map(CardSlot::getInstanceId).toList();
        GameStateUpdate moved = service.applyAction(id, "owner", action("BULK_MOVE", Map.of("instanceIds", deck, "fromZone", "deck", "toZone", "tributeZone")));
        assertThat(moved.getError()).isNull();
        assertThat(owner.getDeck()).isEmpty();
        assertThat(owner.getTributeZone()).extracting(CardSlot::getInstanceId).containsExactlyElementsOf(deck);
        assertThat(owner.getTributeZone()).noneMatch(CardSlot::isFaceDown);

        // The socket dropped and reconnected by itself (no JOIN_ROOM): acting again keeps the room open
        service.registerSession("s1", id, "owner");
        service.handleSessionDisconnect("s1");
        assertThat(owner.isConnected()).isFalse();
        assertThat(test.getEmptySince()).isNotNull();
        service.registerSession("s2", id, "owner");
        assertThat(owner.isConnected()).isTrue();
        assertThat(test.getEmptySince()).isNull();
    }

    @Test
    void anOwnerWaitingAloneCanPlayBothSides() {
        GameRoom waiting = service.createRoom("owner");
        service.applyAction(waiting.getRoomId(), "owner", action("JOIN_ROOM", Map.of("username", "owner")));
        assertThat(service.makeTestRoom(waiting.getRoomId(), "someone")).contains("dueño");
        assertThat(service.makeTestRoom(waiting.getRoomId(), "owner")).isNull();
        assertThat(waiting.isEditor()).isTrue();
        assertThat(waiting.getPlayers()).containsOnlyKeys("owner", RoomService.EDITOR_RIVAL);
        assertThat(service.openRooms()).extracting(GameRoom::getRoomId).doesNotContain(waiting.getRoomId());
        // With a rival in it, it is not possible
        assertThat(service.makeTestRoom(room.getRoomId(), "host")).contains("esperas rival");
    }

    @Test
    void testCardsOnlyExistInATestRoom() {
        assertThat(service.applyAction(room.getRoomId(), "host", action("CREATE_DUMMY", Map.of("zone", "hand", "cardName", "X"))).getError())
                .contains("sala de prueba");
    }

    private CardSlot card(String cardId, boolean starter) {
        CardSlot c = new CardSlot();
        c.setInstanceId("c" + (++ids));
        c.setCardId(cardId);
        c.setCardType("creature");
        c.setStarter(starter);
        c.setFaceDown(true);
        return c;
    }

    private static GameAction action(String type, Map<String, Object> payload) {
        GameAction a = new GameAction();
        a.setType(type);
        a.setPayload(new HashMap<>(payload));
        return a;
    }

    @Test
    void aDeckWithCardsTheEngineDoesNotRunCannotBeChosen() {
        CardSlot done = new CardSlot();
        done.setCardName("Eisten");
        CardSlot roto = new CardSlot();
        roto.setCardName("Roto-G0");
        roto.setUnprogrammed("1 de 1 efectos propios");
        assertThat(DeckLoader.unprogrammedIn(java.util.List.of(done, roto, roto))).isEqualTo("×2 Roto-G0");
        assertThat(DeckLoader.unprogrammedIn(java.util.List.of(done))).isNull();
    }

    @Test
    void aMaterialSentFromItsCardByHandIsFoundWithThePagesPluralType() {
        room.setStatus(GameRoom.RoomStatus.IN_PROGRESS);
        CardSlot arc = card("arc", false);
        arc.setFaceDown(false);
        CardSlot material = card("mat", false);
        arc.getMaterials().add(material);
        room.getPlayer("host").getField().add(arc);

        var update = service.applyAction(room.getRoomId(), "host", action("MOVE_FROM_ATTACHMENT", Map.of(
                "instanceId", material.getInstanceId(), "attachmentOf", arc.getInstanceId(), "attachmentType", "materials",
                "toZone", "tributeZone", "faceDown", false, "position", "bottom")));

        assertThat(update.getError()).isNull();
        assertThat(arc.getMaterials()).isEmpty();
        assertThat(room.getPlayer("host").getTributeZone()).containsExactly(material);
    }

    @Test
    void someoneOutsideTheRoomCannotActOnIt() {
        room.setStatus(GameRoom.RoomStatus.IN_PROGRESS);
        for (String type : List.of("SURRENDER", "FORFEIT", "CLOSE_ROOM", "END_TURN", "MOVE_CARD")) {
            assertThat(service.applyAction(room.getRoomId(), "stranger", action(type, Map.of())).getError())
                    .as(type).isEqualTo("No estás en la sala");
        }
        assertThat(room.getStatus()).isEqualTo(GameRoom.RoomStatus.IN_PROGRESS);
        assertThat(service.getRoom(room.getRoomId())).isNotNull();
    }

    @Test
    void concedingOnlyEndsAGameInProgressAndTheRivalWins() {
        assertThat(service.applyAction(room.getRoomId(), "host", action("SURRENDER", Map.of())).getError())
                .isEqualTo("No hay una partida en curso");
        assertThat(room.getStatus()).isEqualTo(GameRoom.RoomStatus.WAITING);

        room.setStatus(GameRoom.RoomStatus.IN_PROGRESS);
        assertThat(service.applyAction(room.getRoomId(), "guest", action("FORFEIT", Map.of())).getError()).isNull();
        assertThat(room.getStatus()).isEqualTo(GameRoom.RoomStatus.POST_GAME);
        assertThat(room.getWinnerId()).isEqualTo("host");
    }

    @Test
    void onlyTheOwnerClosesTheRoomAndNeverDuringAGame() {
        assertThat(service.applyAction(room.getRoomId(), "guest", action("CLOSE_ROOM", Map.of())).getError()).contains("dueño");
        room.setStatus(GameRoom.RoomStatus.IN_PROGRESS);
        assertThat(service.applyAction(room.getRoomId(), "host", action("CLOSE_ROOM", Map.of())).getError()).contains("en curso");
        room.setStatus(GameRoom.RoomStatus.WAITING);
        assertThat(service.applyAction(room.getRoomId(), "host", action("CLOSE_ROOM", Map.of())).getError()).isNull();
        assertThat(service.getRoom(room.getRoomId())).isNull();
    }

    @Test
    void inAnOnlineGameOnlyTheSiteEditorsUseTheManualActions() {
        room.setStatus(GameRoom.RoomStatus.IN_PROGRESS);
        CardSlot top = room.getPlayer("guest").getDeck().get(0);
        GameAction steal = action("MOVE_CARD", Map.of("instanceId", top.getInstanceId(), "fromZone", "deck", "toZone", "discardPile",
                "targetPlayerId", "guest"));

        assertThat(service.applyAction(room.getRoomId(), "host", steal, false).getError()).contains("partidas de prueba");
        assertThat(service.applyAction(room.getRoomId(), "host", action("DRAW_CARD", Map.of()), false).getError()).contains("partidas de prueba");
        assertThat(room.getPlayer("guest").getDeck()).contains(top);
        // The rules' own flow is still open to every player
        assertThat(service.applyAction(room.getRoomId(), "host", action("SET_SKIP_OPTIONAL", Map.of("value", true)), false).getError()).isNull();
        // An editor fixes the board by hand
        assertThat(service.applyAction(room.getRoomId(), "host", action("DRAW_CARD", Map.of()), true).getError()).isNull();
    }
}
