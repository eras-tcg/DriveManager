package com.drive.drive_manager.role;

import com.drive.drive_manager.simulator.offline.OfflineGames;
import com.drive.drive_manager.simulator.rank.RankedQueue;
import com.drive.drive_manager.simulator.room.RoomService;
import io.jsonwebtoken.Jwts;
import io.jsonwebtoken.security.Keys;
import org.bson.Document;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.SpringBootTest.WebEnvironment;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.context.ApplicationContext;
import org.springframework.data.mongodb.core.MongoTemplate;
import org.springframework.scheduling.config.ScheduledTaskHolder;

import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.util.Collection;
import java.util.Set;
import java.util.TreeSet;
import java.util.stream.Collectors;

import static org.assertj.core.api.Assertions.assertThat;

/** The whole server started in each role, over HTTP (it needs a MongoDB, as DriveManagerApplicationTests). */
@Tag("server")
class RolesContextTest {

    static final String PLAYER = "roles-test-player";

    abstract static class Copy {

        @Autowired ApplicationContext context;
        @Autowired MongoTemplate mongo;
        @Autowired Collection<ScheduledTaskHolder> scheduled;
        @Value("${jwt.secret}") String secret;
        @LocalServerPort int port;

        @BeforeEach
        void aPlayer() {
            mongo.save(new Document("_id", PLAYER).append("username", "Roles").append("tokenVersion", 0), "users");
        }

        String token() {
            return Jwts.builder().subject(PLAYER).claim("token_version", 0)
                    .signWith(Keys.hmacShaKeyFor(secret.getBytes(StandardCharsets.UTF_8))).compact();
        }

        HttpResponse<String> call(String method, String path, String token) throws Exception {
            HttpRequest.Builder request = HttpRequest.newBuilder(URI.create("http://localhost:" + port + path))
                    .method(method, HttpRequest.BodyPublishers.noBody());
            if (token != null) request.header("Authorization", "Bearer " + token);
            try (HttpClient client = HttpClient.newHttpClient()) {
                return client.send(request.build(), HttpResponse.BodyHandlers.ofString());
            }
        }

        int status(String method, String path) throws Exception {
            return call(method, path, token()).statusCode();
        }

        String activity() throws Exception {
            return call("GET", "/api/system/activity", null).body();
        }

        /** The project's tasks that run by themselves, by method. */
        Set<String> tasks() {
            return scheduled.stream().flatMap(h -> h.getScheduledTasks().stream()).map(t -> t.getTask().toString())
                    .filter(t -> t.startsWith("com.drive.")).map(t -> t.substring(t.lastIndexOf('.', t.length()) + 1))
                    .collect(Collectors.toCollection(TreeSet::new));
        }

        boolean has(Class<?> type) {
            return context.getBeanNamesForType(type).length > 0;
        }
    }

    @Nested
    @SpringBootTest(webEnvironment = WebEnvironment.RANDOM_PORT)
    class TheWholeServer extends Copy {

        @Test
        void answersEverythingAndRunsEveryTask() throws Exception {
            assertThat(has(RoomService.class) && has(RankedQueue.class) && has(OfflineGames.class)).isTrue();
            assertThat(tasks()).containsExactly("deleteOrphans", "sweepRooms");
            assertThat(context.containsBean("systemDecks")).isTrue();
            assertThat(status("GET", "/api/drive/health")).isEqualTo(200);
            assertThat(status("GET", "/api/drive/decklists")).isEqualTo(200);
            assertThat(status("GET", "/api/simulator/unprogrammed")).isEqualTo(200);
            assertThat(status("GET", "/api/simulator/ranks/me")).isEqualTo(200);
            assertThat(status("GET", "/api/simulator/matches/me")).isEqualTo(200);
            assertThat(status("POST", "/api/simulator/rooms")).isEqualTo(200);
            assertThat(status("GET", "/api/simulator/queue")).isEqualTo(200);
            assertThat(status("POST", "/api/simulator/matches/unknown/replay")).isEqualTo(404);
            assertThat(call("GET", "/api/simulator/rooms", null).statusCode()).isEqualTo(401);
            // As before the roles: nothing about the game apart
            assertThat(activity()).contains("idleSeconds", "activeRooms", "startedAt").doesNotContain("gameWanted", "siteUsed");
        }
    }

    @Nested
    @SpringBootTest(webEnvironment = WebEnvironment.RANDOM_PORT, properties = "eras.role=plataforma")
    class ThePlatform extends Copy {

        @Test
        void hasNoRoomsAndSaysTheGameIsOff() throws Exception {
            // The checks that repeat by themselves are nobody on the site
            assertThat(call("GET", "/api/drive/health", null).statusCode()).isEqualTo(200);
            assertThat(call("GET", "/api/simulator/health", null).statusCode()).isEqualTo(409);
            assertThat(activity()).contains("\"siteUsedSeconds\":null", "\"gameWantedSeconds\":null");
            assertThat(has(RoomService.class) || has(RankedQueue.class) || has(OfflineGames.class)).isFalse();
            assertThat(tasks()).containsExactly("deleteOrphans");
            assertThat(context.containsBean("systemDecks")).isTrue();
            assertThat(status("GET", "/api/drive/decklists")).isEqualTo(200);
            assertThat(status("GET", "/api/simulator/unprogrammed")).isEqualTo(200);
            assertThat(status("GET", "/api/simulator/ranks/me")).isEqualTo(200);
            assertThat(status("GET", "/api/simulator/matches/me")).isEqualTo(200);
            assertThat(activity()).containsPattern("\"siteUsedSeconds\":\\d");

            // Without a session nobody turns the game on
            assertThat(call("POST", "/api/simulator/rooms", null).statusCode()).isEqualTo(401);
            assertThat(call("GET", "/api/simulator/health", null).statusCode()).isEqualTo(409);
            assertThat(call("GET", "/api/simulator/health", "not-a-token").statusCode()).isEqualTo(409);
            assertThat(call("GET", "/ws", null).statusCode()).isEqualTo(409);
            assertThat(activity()).contains("\"activeRooms\":0", "\"gameWantedSeconds\":null");

            HttpResponse<String> off = call("POST", "/api/simulator/rooms", token());
            assertThat(off.statusCode()).isEqualTo(409);
            assertThat(off.body()).contains("\"code\":\"GAME_OFF\"");
            assertThat(activity()).containsPattern("\"gameWantedSeconds\":\\d");
        }
    }

    @Nested
    @SpringBootTest(webEnvironment = WebEnvironment.RANDOM_PORT, properties = "eras.role=juego")
    class TheGame extends Copy {

        @Test
        void answersOnlyTheRoomsAndLeavesThePlatformsTasks() throws Exception {
            assertThat(has(RoomService.class) && has(RankedQueue.class) && has(OfflineGames.class)).isTrue();
            assertThat(tasks()).containsExactly("publish", "sweepRooms");
            assertThat(context.containsBean("systemDecks")).isFalse();
            assertThat(call("GET", "/api/simulator/health", null).statusCode()).isEqualTo(200);
            assertThat(status("POST", "/api/simulator/rooms")).isEqualTo(200);
            assertThat(status("GET", "/api/simulator/queue")).isEqualTo(200);

            assertThat(status("GET", "/api/drive/decklists")).isEqualTo(404);
            assertThat(status("POST", "/api/drive/missions/me/claim")).isEqualTo(404);
            assertThat(status("GET", "/api/simulator/ranks/me")).isEqualTo(404);
            assertThat(status("GET", "/api/simulator/matches/me")).isEqualTo(404);
            assertThat(activity()).contains("idleSeconds", "activeRooms").doesNotContain("gameWanted");
        }
    }
}
