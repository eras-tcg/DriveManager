package com.drive.drive_manager.simulator.replay;

import com.drive.drive_manager.role.OnRole;
import com.drive.drive_manager.role.ServerRole;
import com.drive.drive_manager.simulator.room.GameRoom;
import com.drive.drive_manager.simulator.room.RoomService;
import org.bson.Document;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.Map;

/** Watching a kept game again: a room of the game, apart from the history itself ({@link MatchController}). */
@RestController
@OnRole({ServerRole.ALL, ServerRole.GAME})
public class ReplayController {

    private final MatchHistory history;
    private final RoomService rooms;

    public ReplayController(MatchHistory history, RoomService rooms) {
        this.history = history;
        this.rooms = rooms;
    }

    /**
     * Opens a room to watch the game again (its players and the administrators): {roomId, sameRules}; sameRules false
     * when the cards' rules changed since (the replay may differ). 404 when its log is gone.
     */
    @PostMapping("/api/simulator/matches/{id}/replay")
    public ResponseEntity<Map<String, Object>> replay(Authentication auth, @PathVariable String id) throws java.io.IOException {
        if (auth == null || !auth.isAuthenticated()) return ResponseEntity.status(401).build();
        Document match = history.get(id);
        if (match == null) return ResponseEntity.notFound().build();
        if (!MatchController.mayWatch(auth, match)) return ResponseEntity.status(403).build();
        MatchHistory.Replayable log = history.log(id);
        if (log == null) return ResponseEntity.status(404).body(Map.of("message", "La repetición de esta partida ya no está disponible"));
        GameRoom room = rooms.openReplay(auth.getName(), log.setup(), log.actions(), log.cards());
        return ResponseEntity.ok(Map.of("roomId", room.getRoomId(), "sameRules", log.sameRules()));
    }
}
