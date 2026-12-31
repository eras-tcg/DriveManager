package com.drive.drive_manager.simulator.room;

import com.drive.drive_manager.role.OnRole;
import com.drive.drive_manager.role.ServerRole;
import org.springframework.data.mongodb.core.MongoTemplate;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.Map;

/** Whether the rooms are up (public: the deploy's check, and the site while it waits for the game to start). */
@RestController
@OnRole({ServerRole.ALL, ServerRole.GAME})
public class GameHealthController {

    private final MongoTemplate mongo;

    public GameHealthController(MongoTemplate mongo) {
        this.mongo = mongo;
    }

    @GetMapping(ServerRole.GAME_HEALTH)
    public ResponseEntity<Map<String, String>> health() {
        try {
            mongo.executeCommand("{ ping: 1 }");
            return ResponseEntity.ok(Map.of("state", "ready"));
        } catch (RuntimeException e) {
            return ResponseEntity.status(503).body(Map.of("state", "database"));
        }
    }
}
