package com.drive.drive_manager.role;

import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/** Each path belongs to one copy only, and without a role the server answers them all. */
@Tag("server")
class ServerRoleTest {

    @Test
    void withoutARoleItIsTheWholeServer() {
        assertThat(ServerRole.of((String) null)).isEqualTo(ServerRole.ALL);
        assertThat(ServerRole.of(" ")).isEqualTo(ServerRole.ALL);
        assertThat(ServerRole.of("todo")).isEqualTo(ServerRole.ALL);
        assertThat(ServerRole.of("Plataforma")).isEqualTo(ServerRole.PLATFORM);
        assertThat(ServerRole.of("juego")).isEqualTo(ServerRole.GAME);
    }

    @Test
    void anUnknownRoleIsRefused() {
        assertThatThrownBy(() -> ServerRole.of("juegos")).isInstanceOf(IllegalArgumentException.class).hasMessageContaining("juegos");
    }

    @ParameterizedTest
    @ValueSource(strings = {"/ws", "/ws/info", "/api/simulator/health", "/api/simulator/rooms", "/api/simulator/rooms/ab12", "/api/simulator/rooms/ab12/solo",
            "/api/simulator/queue", "/api/simulator/offline-games", "/api/simulator/card-names", "/api/simulator/matches/66f0/replay"})
    void theGamesPaths(String path) {
        assertThat(ServerRole.GAME.owns(path)).isTrue();
        assertThat(ServerRole.PLATFORM.owns(path)).isFalse();
        assertThat(ServerRole.ALL.owns(path)).isTrue();
    }

    @ParameterizedTest
    @ValueSource(strings = {"/api/drive/health", "/api/cards", "/api/drive/decklists", "/api/drive/missions/me", "/api/simulator/unprogrammed", "/api/simulator/ranks/me",
            "/api/simulator/ranks/challengers", "/api/simulator/matches/me", "/api/simulator/matches/66f0", "/wsx", "/api/simulator/roomsx"})
    void thePlatformsPaths(String path) {
        assertThat(ServerRole.GAME.owns(path)).isFalse();
        assertThat(ServerRole.PLATFORM.owns(path)).isTrue();
        assertThat(ServerRole.ALL.owns(path)).isTrue();
    }

    @Test
    void everyCopyTellsItsOwnActivity() {
        for (ServerRole role : ServerRole.values()) assertThat(role.owns(ServerRole.ACTIVITY)).isTrue();
    }
}
