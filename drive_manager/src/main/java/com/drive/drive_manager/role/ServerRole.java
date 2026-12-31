package com.drive.drive_manager.role;

import org.springframework.core.env.Environment;

import java.util.Arrays;
import java.util.Locale;
import java.util.regex.Pattern;

/**
 * What this copy of the server runs ({@code eras.role}, ERAS_ROLE): everything (the default), only the site's platform
 * (cards, decks, shop, missions, history) or only the game (the rooms and what goes on inside them). The platform and
 * the game are the same image and share the database; the proxy in front sends each path to its copy ({@link #owns}).
 * Design: "Plan - El juego como servicio aparte" in the vault.
 */
public enum ServerRole {
    ALL("todo"), PLATFORM("plataforma"), GAME("juego");

    public static final String PROPERTY = "eras.role";
    /** Asked to know whether the game is up; asked with a session while it is off, it also asks for it to be started. */
    public static final String GAME_HEALTH = "/api/simulator/health";
    /** Asked by the server that hosts the copies: both answer, each for itself. */
    public static final String ACTIVITY = "/api/system/activity";

    /**
     * What needs the rooms or the engine's rules. The rest of /api/simulator (ranks, the history, the cards not
     * programmed) only reads the database, so the platform answers it with the game off. nginx has the same list
     * (infra, aws/instance/nginx/game.inc).
     */
    private static final Pattern GAME_PATH = Pattern.compile(
            "^(/ws(/.*)?|/api/simulator/(health|rooms|queue|offline-games|card-names)(/.*)?|/api/simulator/matches/[^/]+/replay)$");

    private final String value;

    ServerRole(String value) {
        this.value = value;
    }

    public String value() {
        return value;
    }

    public static boolean isGamePath(String path) {
        return path != null && GAME_PATH.matcher(path).matches();
    }

    /** Whether this copy answers the path. */
    public boolean owns(String path) {
        return this == ALL || ACTIVITY.equals(path) || (this == GAME) == isGamePath(path);
    }

    /** An unknown role stops the start: a copy that guessed it could do the other's work twice. */
    public static ServerRole of(String value) {
        if (value == null || value.isBlank()) return ALL;
        String wanted = value.trim().toLowerCase(Locale.ROOT);
        return Arrays.stream(values()).filter(r -> r.value.equals(wanted)).findFirst().orElseThrow(() ->
                new IllegalArgumentException(PROPERTY + " debe ser todo, plataforma o juego, no «" + value + "»"));
    }

    public static ServerRole of(Environment env) {
        return of(env.getProperty(PROPERTY));
    }
}
