package com.drive.drive_manager.simulator.replay;

import org.bson.Document;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;

/**
 * The game history: the signed-in player's games, newest first, and one game (to its players and the
 * administrators, manage_users).
 */
@RestController
@RequestMapping("/api/simulator/matches")
public class MatchController {

    /** The most games a page holds. */
    static final int MAX_PAGE = 50;

    private final MatchHistory history;

    public MatchController(MatchHistory history) {
        this.history = history;
    }

    @GetMapping("/me")
    public ResponseEntity<List<Document>> mine(Authentication auth, @RequestParam(defaultValue = "0") int page,
                                               @RequestParam(defaultValue = "20") int size) {
        if (auth == null || !auth.isAuthenticated()) return ResponseEntity.status(401).build();
        return ResponseEntity.ok(history.of(auth.getName(), page, Math.max(1, Math.min(MAX_PAGE, size))));
    }

    @GetMapping("/{id}")
    public ResponseEntity<Document> one(Authentication auth, @PathVariable String id) {
        if (auth == null || !auth.isAuthenticated()) return ResponseEntity.status(401).build();
        Document match = history.get(id);
        if (match == null) return ResponseEntity.notFound().build();
        return mayWatch(auth, match) ? ResponseEntity.ok(match) : ResponseEntity.status(403).build();
    }

    /** Its players and the administrators (manage_users). */
    static boolean mayWatch(Authentication auth, Document match) {
        boolean player = match.getList("playerIds", String.class, List.of()).contains(auth.getName());
        return player || auth.getAuthorities().stream().anyMatch(a -> "manage_users".equals(a.getAuthority()));
    }
}
