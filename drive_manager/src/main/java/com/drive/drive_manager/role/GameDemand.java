package com.drive.drive_manager.role;

import org.springframework.stereotype.Component;

import java.time.Clock;
import java.util.concurrent.atomic.AtomicReference;

/**
 * When a signed-in player last needed the game while it was off (the platform's copy only). The server that hosts the
 * copies reads it (GET /api/system/activity, {@code gameWantedSeconds}) and starts the game's container: the platform
 * itself has no hold on the containers.
 */
@Component
public class GameDemand {

    private final Clock clock;
    private final AtomicReference<Long> wantedAt = new AtomicReference<>();

    public GameDemand() {
        this(Clock.systemUTC());
    }

    GameDemand(Clock clock) {
        this.clock = clock;
    }

    public void want() {
        wantedAt.set(clock.millis());
    }

    /** Seconds since the game was last needed; null when it never was. */
    public Long secondsAgo() {
        Long at = wantedAt.get();
        return at == null ? null : Math.max(0, (clock.millis() - at) / 1000);
    }
}
