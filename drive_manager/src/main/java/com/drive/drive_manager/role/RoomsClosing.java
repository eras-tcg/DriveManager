package com.drive.drive_manager.role;

import org.springframework.stereotype.Component;

/**
 * Whether this copy is about to stop and its rooms are closed ({@code simulator/room/MaintenanceClose}): from then on the
 * game's paths answer that the game is off ({@link RoleFilter}), so the site waits for the next copy instead of getting a
 * room that is about to vanish.
 */
@Component
public class RoomsClosing {

    private volatile boolean closing;

    public void start() {
        closing = true;
    }

    public boolean isClosing() {
        return closing;
    }
}
