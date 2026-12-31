package com.drive.drive_manager.simulator.catalog;

import com.drive.drive_manager.role.OnRole;
import com.drive.drive_manager.role.ServerRole;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

/** The game apart leaves in the database which cards its engine runs: on starting, and now and then while it is on. */
@Component
@OnRole(ServerRole.GAME)
class ProgrammedCardsReport {

    private static final Logger log = LoggerFactory.getLogger(ProgrammedCardsReport.class);

    private final ProgrammedCards cards;

    ProgrammedCardsReport(ProgrammedCards cards) {
        this.cards = cards;
    }

    @Scheduled(initialDelay = 1_000, fixedDelay = 300_000)
    void publish() {
        try {
            cards.publish();
        } catch (RuntimeException e) {
            log.warn("Could not keep which cards are programmed: {}", e.toString());
        }
    }
}
