package com.drive.drive_manager.service;

import com.drive.drive_manager.role.OnRole;
import com.drive.drive_manager.role.ServerRole;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

import java.util.List;

/** Every hour, the images of users that no longer exist are deleted (icons, playmats, banners): by one copy of the server. */
@Component
@OnRole({ServerRole.ALL, ServerRole.PLATFORM})
class UserImageCleanup {

    private static final Logger log = LoggerFactory.getLogger(UserImageCleanup.class);

    private final List<UserImageStore> stores;

    UserImageCleanup(List<UserImageStore> stores) {
        this.stores = stores;
    }

    @Scheduled(initialDelay = 120_000, fixedDelay = 3_600_000)
    void deleteOrphans() {
        for (UserImageStore store : stores) {
            try {
                store.deleteOrphans();
            } catch (RuntimeException e) {
                log.warn("Could not look for images of removed users ({}): {}", store.getClass().getSimpleName(), e.toString());
            }
        }
    }
}
