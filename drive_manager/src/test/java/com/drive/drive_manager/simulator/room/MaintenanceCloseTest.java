package com.drive.drive_manager.simulator.room;

import com.drive.drive_manager.role.GameDemand;
import com.drive.drive_manager.role.RoleFilter;
import com.drive.drive_manager.role.RoomsClosing;
import com.drive.drive_manager.role.ServerRole;
import com.drive.drive_manager.simulator.bot.BotMatch;
import com.drive.drive_manager.simulator.bot.BotPlayer;
import com.drive.drive_manager.simulator.bot.BotRooms;
import com.drive.drive_manager.simulator.mission.MissionHooks;
import com.drive.drive_manager.simulator.replay.MatchReplayTest;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.springframework.mock.web.MockFilterChain;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpServletResponse;
import org.springframework.messaging.simp.SimpMessagingTemplate;
import org.springframework.test.util.ReflectionTestUtils;

import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.argThat;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.clearInvocations;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.verifyNoMoreInteractions;

/** The server stops for maintenance: its rooms close telling why, and the games cut count for nobody. */
@Tag("server")
class MaintenanceCloseTest {

    private final RoomService service = new RoomService();
    private final MatchReplayTest.Kept kept = new MatchReplayTest.Kept();
    private final SimpMessagingTemplate messages = mock(SimpMessagingTemplate.class);
    private final MissionHooks hooks = mock(MissionHooks.class);

    MaintenanceCloseTest() {
        ReflectionTestUtils.setField(service, "history", kept);
        ReflectionTestUtils.setField(service, "messagingTemplate", messages);
    }

    private void act(String roomId, String userId, String type, Map<String, Object> payload) {
        assertThat(service.applyAction(roomId, userId, BotPlayer.action(type, payload), false).getError()).isNull();
    }

    /** A ranked game between two players, under way. */
    private GameRoom rankedGame() {
        GameRoom room = service.createRoom("owner", RoomOptions.RANKED);
        String id = room.getRoomId();
        act(id, "owner", "JOIN_ROOM", Map.of("username", "Ana"));
        act(id, "guest", "JOIN_ROOM", Map.of("username", "Beto"));
        int[] ids = {0};
        BotMatch.seat(room.getPlayer("owner"), "st1", ids);
        BotMatch.seat(room.getPlayer("guest"), "st3", ids);
        act(id, "guest", "SET_READY", Map.of("ready", true));
        act(id, "owner", "SET_READY", Map.of("ready", true));
        assertThat(RoomGuard.playing(room)).isTrue();
        return room;
    }

    private void close() {
        service.hooks = hooks;
        clearInvocations(messages);
        service.members.closeForMaintenance();
    }

    private void told(String userId, GameRoom room) {
        verify(messages).convertAndSendToUser(eq(userId), eq("/queue/room/" + room.getRoomId()),
                argThat((Object u) -> RoomMembership.MAINTENANCE.equals(((GameStateUpdate) u).getEvent())));
    }

    @Test
    void aGameBetweenTwoPlayersIsToldToBothAndCountsForNobody() {
        GameRoom room = rankedGame();
        close();
        told("owner", room);
        told("guest", room);
        assertThat(kept.games).isEmpty();
        verifyNoInteractions(hooks);
        assertThat(service.activeRooms()).isZero();
    }

    @Test
    void whoWasDisconnectedDoesNotAbandonIt() {
        GameRoom room = rankedGame();
        PlayerState guest = room.getPlayer("guest");
        guest.setConnected(false);
        guest.setDisconnectedAt(System.currentTimeMillis() - 60_000);
        close();
        clearInvocations(messages);
        // Gone after the grace: with the room still open this sweep would give the owner the game
        service.sweepRooms();
        assertThat(kept.games).isEmpty();
        verifyNoInteractions(hooks);
        verifyNoMoreInteractions(messages);
    }

    @Test
    void theirConnectionsDroppingAfterwardsChangesNothing() {
        GameRoom room = rankedGame();
        service.registerSession("s1", room.getRoomId(), "owner");
        service.registerSession("s2", room.getRoomId(), "guest");
        close();
        clearInvocations(messages);
        service.handleSessionDisconnect("s1");
        service.handleSessionDisconnect("s2");
        service.sweepRooms();
        assertThat(kept.games).isEmpty();
        verifyNoMoreInteractions(messages);
    }

    @Test
    void aRankedGameAgainstTheBotIsNotLost() {
        GameRoom room = service.createRoom("owner", RoomOptions.RANKED_BOT);
        act(room.getRoomId(), "owner", "JOIN_ROOM", Map.of("username", "Ana"));
        int[] ids = {0};
        BotMatch.seat(room.getPlayer("owner"), "st1", ids);
        BotMatch.seat(room.getPlayer(BotRooms.BOT), "st1", ids);
        room.getPlayer(BotRooms.BOT).setReady(true);
        act(room.getRoomId(), "owner", "SET_READY", Map.of("ready", true));
        assertThat(RoomGuard.playing(room)).isTrue();
        close();
        told("owner", room);
        verify(messages, never()).convertAndSendToUser(eq(BotRooms.BOT), any(), any(Object.class));
        service.sweepRooms();
        assertThat(kept.games).isEmpty();
        verifyNoInteractions(hooks);
    }

    @Test
    void aStoppingCopyOpensNoRoomAndSaysTheGameIsOff() throws Exception {
        RoomsClosing closing = new RoomsClosing();
        RoleFilter filter = new RoleFilter(ServerRole.ALL, new GameDemand(), closing);
        assertThat(status(filter, "/api/simulator/rooms")).isEqualTo(200);
        closing.start();
        assertThat(status(filter, "/api/simulator/rooms")).isEqualTo(409);
        assertThat(status(filter, "/api/simulator/health")).isEqualTo(409);
        assertThat(status(filter, "/api/drive/decklists")).isEqualTo(200);
    }

    private static int status(RoleFilter filter, String path) throws Exception {
        MockHttpServletRequest request = new MockHttpServletRequest("POST", path);
        MockHttpServletResponse response = new MockHttpServletResponse();
        filter.doFilter(request, response, new MockFilterChain());
        return response.getStatus();
    }
}
