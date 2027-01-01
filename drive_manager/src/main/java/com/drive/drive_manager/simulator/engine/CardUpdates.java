package com.drive.drive_manager.simulator.engine;

import com.drive.drive_manager.role.OnRole;
import com.drive.drive_manager.role.ServerRole;
import com.drive.drive_manager.simulator.catalog.ProgrammedCards;
import jakarta.annotation.PreDestroy;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.stereotype.Component;

import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.TimeUnit;

/**
 * Looks for published cards every minute while the games' server is on, so a card is played without waiting for it to
 * restart. On a thread of its own (a slow site must not hold the rooms' sweep), and it does not count as someone using the
 * site: the server still goes to sleep when nobody does.
 */
@Component
@OnRole({ServerRole.ALL, ServerRole.GAME})
class CardUpdates implements ApplicationRunner {

    private static final Logger log = LoggerFactory.getLogger(CardUpdates.class);
    static final long EVERY_SECONDS = 60;

    private final ProgrammedCards programmed;
    private final ScheduledExecutorService clock = Executors.newSingleThreadScheduledExecutor(r -> {
        Thread t = new Thread(r, "card-updates");
        t.setDaemon(true);
        return t;
    });

    CardUpdates(ProgrammedCards programmed) {
        this.programmed = programmed;
    }

    @Override
    public void run(ApplicationArguments args) {
        // A local build runs its own cards, always
        if (CardVersions.process().latest().number() <= 0) return;
        clock.scheduleWithFixedDelay(this::look, EVERY_SECONDS, EVERY_SECONDS, TimeUnit.SECONDS);
    }

    private void look() {
        // Nothing may escape: the clock would stop looking
        try {
            CardVersions versions = CardVersions.process();
            versions.refresh();
            // Also when an offline game brought them in between
            programmed.changedTo(versions.latest().id());
        } catch (RuntimeException e) {
            log.warn("No se pudo revisar si hay cartas publicadas: {}", e.toString());
        }
    }

    @PreDestroy
    void stop() {
        clock.shutdownNow();
    }
}
