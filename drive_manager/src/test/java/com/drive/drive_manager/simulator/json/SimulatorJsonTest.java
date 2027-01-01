package com.drive.drive_manager.simulator.json;

import com.drive.drive_manager.simulator.engine.GameRandom;
import com.drive.drive_manager.simulator.bot.BotMatch;
import com.drive.drive_manager.simulator.bot.BotPlayer;
import com.drive.drive_manager.simulator.bot.HeuristicBot;
import com.drive.drive_manager.simulator.replay.MatchReplay;
import com.drive.drive_manager.simulator.room.GameRoom;
import com.drive.drive_manager.simulator.room.GameStateUpdate;
import com.drive.drive_manager.simulator.room.RoomService;
import com.drive.drive_manager.simulator.room.StateMask;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Tag;
import tools.jackson.databind.json.JsonMapper;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.util.HexFormat;
import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * What the simulator sends and sums up as JSON stays the same now that the Jackson annotations left the engine's
 * classes for the mix-ins ({@link SimulatorJson}): the rooms and updates the players receive, and the fingerprints
 * that confirm a kept game replays the same. The sums were taken with the annotations still on the classes; st1-st2
 * was taken again after the rules fixes of PR #105 (that game plays differently since). Both taken again on 2026-11-29:
 * during the mulligan each starter is set aside (starterAside) instead of on the field, and both join the hands once
 * both players kept theirs; only the mulligan's room and updates changed (LocalMatchTest compares the messages: every
 * later one is the same, byte for byte, and the games end as before). Later that day: the starter is chosen in the game
 * when a deck has several Iniciadores (st1-st2-11: the bot's SELECT_STARTER, one update more), and a player's view leaves
 * out the rival's deck list (both games' views). Merged with the removal of Celeridad: st3-st4-12 takes both changes
 * (Celeridad moved it by itself); st1-st2-11 did not change with Celeridad and keeps the starter's sums.
 * The end phase in rounds (designer, 2026-11-29): st3-st4-12 has two end phases where something was chained, each
 * followed by a second round (one TURN_END more, "vuelta 2", and in one of them Rey Franco says again it cannot be
 * activated); the game plays the same actions to the same winner, only the ids after those lines moved by one.
 * Later that day, without the general guard (each end-of-turn effect is "una vez por turno" by its limit): the same
 * timeline and history; only the ids moved (an effect its limit stops is still made, with its id, before it is left out).
 * 2026-12-13, st3-st4-12 (approved by the owner): a TAP event's data names the card whose effect exhausted ("byCard") and
 * marks an exhaust paid as a cost ("byCost"). Summed up without the keys byCard, byEffect and byCost, both games give the
 * same sums before and after the change: the same game, only that data.
 * 2027-01-01, st1-st2-11 (approved by the owner): the effects Ddraig and Saildreik give are "una vez por turno", as their
 * current text says, so Dragón Carmesí, reactivated, no longer repeats them in the turn: from its second attack the game
 * plays otherwise, to the same winner. In it the engine refuses an answer of the bot (Falanx's materials), so a refusal is
 * now told to the bot, as the server does; with the earlier cards the four sums are the same with and without that.
 */
@Tag("deep")
class SimulatorJsonTest {

    /** Per game: the JSON of the room and of each update after every action, and the fingerprints, summed up. */
    /** Per game: what each player is sent of every update (StateMask.forViewer, as a player and as an editor), summed up. */
    private static final Map<String, String> VIEWS = Map.of(
            "st1-st2-11", "04f5a5732eb243bfbdcd0f7498e0f52b",
            // 2026-12-13: only the TAP events' data changed (byCard, byCost; approved by the owner)
            "st3-st4-12", "f9071f74020f488ead4cf767bc9c1381");

    private static final Map<String, String> GOLDEN = Map.of(
            "st1-st2-11", "bb458dd6c3b69e0f135678ea97dd72c3",
            // 2026-12-13: only the TAP events' data changed (byCard, byCost; approved by the owner)
            "st3-st4-12", "6ed82aca4ee48ada94acafeb5a518d9c");

    @Test
    void sendsAndSumsUpAsBefore() throws Exception {
        JsonMapper json = SimulatorJson.configure(JsonMapper.builder()).build();
        Map<String, String> sums = new java.util.LinkedHashMap<>();
        for (String game : List.of("st1-st2-11", "st3-st4-12")) {
            String[] g = game.split("-");
            sums.put(game, play(json, g[0], g[1], Long.parseLong(g[2])));
        }
        assertThat(sums).isEqualTo(GOLDEN);
    }

    @Test
    void eachPlayerSeesAsBefore() throws Exception {
        JsonMapper json = SimulatorJson.configure(JsonMapper.builder()).build();
        Map<String, String> sums = new java.util.LinkedHashMap<>();
        for (String game : List.of("st1-st2-11", "st3-st4-12")) {
            String[] g = game.split("-");
            sums.put(game, play(json, g[0], g[1], Long.parseLong(g[2]), true));
        }
        assertThat(sums).isEqualTo(VIEWS);
    }

    private static String play(JsonMapper json, String hostDeck, String guestDeck, long seed) throws Exception {
        return play(json, hostDeck, guestDeck, seed, false);
    }

    private static String play(JsonMapper json, String hostDeck, String guestDeck, long seed, boolean views) throws Exception {
        RoomService service = new RoomService();
        GameRoom room = service.createRoom("host");
        room.setRandom(new GameRandom(seed));
        room.setCreatedAt(java.time.Instant.EPOCH);
        String id = room.getRoomId();
        service.applyAction(id, "host", BotPlayer.action("JOIN_ROOM", Map.of("username", "Ana")), false);
        service.applyAction(id, "guest", BotPlayer.action("JOIN_ROOM", Map.of("username", "Beto")), false);
        int[] ids = {0};
        BotMatch.seat(room.getPlayer("host"), hostDeck, ids);
        BotMatch.seat(room.getPlayer("guest"), guestDeck, ids);
        BotPlayer bot = new HeuristicBot();
        bot.seed(seed);
        MessageDigest sum = MessageDigest.getInstance("SHA-256");
        for (int actions = 0; actions < 400 && room.getStatus() != GameRoom.RoomStatus.POST_GAME; actions++) {
            boolean moved = false;
            for (String seat : List.of("host", "guest")) {
                var action = bot.next(room, seat);
                if (action == null) continue;
                GameStateUpdate update = service.applyAction(id, seat, action, false);
                // As the server: a refused move is told to the bot, which tries another one
                if (update != null && update.getError() != null) bot.refused(action, update.getError());
                else bot.played(room, action);
                // The history's lines carry the time they were written ("ts", left out of the sums); the room's JSON
                // leaves them out altogether, the players' views keep them (the history is masked too)
                if (!views) {
                    room.getEventLog().clear();
                    if (update != null) update.setEventLog(null);
                }
                if (views) {
                    if (update != null && update.getError() == null) {
                        for (String viewer : List.of("host", "guest")) for (boolean manual : new boolean[] {false, true}) {
                            sum.update(stable(json, StateMask.forViewer(update, viewer, manual)));
                        }
                    }
                } else {
                    sum.update(stable(json, room));
                    sum.update(stable(json, update));
                    sum.update(MatchReplay.fingerprint(room).getBytes(StandardCharsets.UTF_8));
                }
                moved = true;
                break;
            }
            if (!moved) break;
        }
        return HexFormat.of().formatHex(sum.digest()).substring(0, 32);
    }

    /**
     * The JSON without what changes from run to run whatever the game: the clock, the room's random id, and the order
     * of the events' data (Map.of has a different order in each run of the JVM): its keys are sorted.
     */
    private static byte[] stable(JsonMapper json, Object value) {
        return json.writeValueAsString(stable(json.valueToTree(value))).getBytes(StandardCharsets.UTF_8);
    }

    private static tools.jackson.databind.JsonNode stable(tools.jackson.databind.JsonNode node) {
        if (node instanceof tools.jackson.databind.node.ObjectNode object) {
            tools.jackson.databind.node.ObjectNode sorted = tools.jackson.databind.node.JsonNodeFactory.instance.objectNode();
            new java.util.TreeSet<>(object.propertyNames()).forEach(name -> {
                if (!List.of("ts", "roomId", "createdAt").contains(name)) sorted.set(name, stable(object.get(name)));
            });
            return sorted;
        }
        if (node != null && node.isArray()) {
            tools.jackson.databind.node.ArrayNode array = tools.jackson.databind.node.JsonNodeFactory.instance.arrayNode();
            node.forEach(item -> array.add(stable(item)));
            return array;
        }
        return node;
    }
}
