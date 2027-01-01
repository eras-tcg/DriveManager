package com.drive.drive_manager.simulator.engine;

import com.drive.drive_manager.role.OnRole;
import com.drive.drive_manager.role.ServerRole;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.stereotype.Component;

/** A broken card file stops the start, instead of the first game that needs it. */
@Component
@OnRole({ServerRole.ALL, ServerRole.GAME})
class CardFilesCheck implements ApplicationRunner {

    private static final Logger log = LoggerFactory.getLogger(CardFilesCheck.class);

    @Override
    public void run(ApplicationArguments args) {
        CardVersions.Version cards = CardVersions.process().latest();
        log.info("Cartas programadas cargadas: {} (versión {}, {}, {})", CardEffects.definitions().size(), cards.number(), cards.id(),
                cards.published() ? "publicadas" : "de la imagen");
    }
}
