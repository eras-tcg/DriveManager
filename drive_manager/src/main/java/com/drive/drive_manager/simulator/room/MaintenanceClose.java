package com.drive.drive_manager.simulator.room;

import com.drive.drive_manager.role.OnRole;
import com.drive.drive_manager.role.RoomsClosing;
import com.drive.drive_manager.role.ServerRole;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.context.ApplicationContext;
import org.springframework.context.event.ContextClosedEvent;
import org.springframework.context.event.EventListener;
import org.springframework.core.Ordered;
import org.springframework.core.annotation.Order;
import org.springframework.stereotype.Component;

/**
 * The server is told to stop (a deploy: {@code docker stop}): before anything of it stops, every room is closed telling
 * its players that it is for maintenance, and a few seconds go by for the message to arrive. The container needs a grace
 * period longer than that (stop_grace_period, infra's eras-up).
 */
@Component
@OnRole({ServerRole.ALL, ServerRole.GAME})
public class MaintenanceClose {

    /** For the message to reach the players before their connections are cut. */
    static final long NOTICE_MS = 3_000;
    private static final Logger log = LoggerFactory.getLogger(MaintenanceClose.class);

    private final RoomService rooms;
    private final RoomsClosing closing;
    private final ApplicationContext context;

    public MaintenanceClose(RoomService rooms, RoomsClosing closing, ApplicationContext context) {
        this.rooms = rooms;
        this.closing = closing;
        this.context = context;
    }

    /** First of all: the threads that send the messages stop with this same event. */
    @EventListener
    @Order(Ordered.HIGHEST_PRECEDENCE)
    public void onStop(ContextClosedEvent event) {
        if (event.getApplicationContext() != context) return;
        closing.start();
        int told = rooms.members.closeForMaintenance();
        if (told == 0) return;
        log.info("{} salas cerradas por mantenimiento", told);
        try {
            Thread.sleep(NOTICE_MS);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        }
    }
}
