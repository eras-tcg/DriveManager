package com.drive.drive_manager.controller;

import com.drive.drive_manager.role.GameDemand;
import com.drive.drive_manager.role.ServerRole;
import com.drive.drive_manager.service.ActivityTracker;
import com.drive.drive_manager.simulator.room.RoomService;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.core.env.Environment;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.LinkedHashMap;
import java.util.Map;

/**
 * For a server that sleeps until someone visits the site:
 * GET /api/system/activity → how long nobody has used it and the simulator rooms with players (the idle check, open).
 * With the game apart, each copy answers for itself, and the platform's also says how long ago someone used the site
 * ({@code siteUsedSeconds}) and how long ago a player needed the game while it was off ({@code gameWantedSeconds}), null:
 * never. The server starts the game by them: as soon as someone is on the site, before they ask for a room.
 */
@RestController
public class SystemController {

    private final ActivityTracker activityTracker;
    private final ObjectProvider<RoomService> roomService;
    private final GameDemand gameDemand;
    private final ServerRole role;

    public SystemController(ActivityTracker activityTracker, ObjectProvider<RoomService> roomService, GameDemand gameDemand, Environment env) {
        this.activityTracker = activityTracker;
        this.roomService = roomService;
        this.gameDemand = gameDemand;
        this.role = ServerRole.of(env);
    }

    @GetMapping(ServerRole.ACTIVITY)
    public Map<String, Object> activity() {
        RoomService rooms = roomService.getIfAvailable();
        Map<String, Object> body = new LinkedHashMap<>();
        body.put("idleSeconds", activityTracker.idleSeconds());
        body.put("activeRooms", rooms == null ? 0 : rooms.activeRooms());
        body.put("startedAt", activityTracker.startedAt().toString());
        if (role == ServerRole.PLATFORM) {
            body.put("siteUsedSeconds", activityTracker.usedSecondsAgo());
            body.put("gameWantedSeconds", gameDemand.secondsAgo());
        }
        return body;
    }
}
