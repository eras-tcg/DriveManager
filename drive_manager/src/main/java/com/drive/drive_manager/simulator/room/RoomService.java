package com.drive.drive_manager.simulator.room;

import com.drive.drive_manager.role.OnRole;
import com.drive.drive_manager.role.ServerRole;
import com.drive.drive_manager.service.ActivityTracker;
import com.drive.drive_manager.service.AvatarService;
import com.drive.drive_manager.service.PlaymatService;
import com.drive.drive_manager.service.PreferencesService;
import com.drive.drive_manager.simulator.bot.BotRooms;
import com.drive.drive_manager.simulator.bot.RoomBots;
import com.drive.drive_manager.simulator.engine.CardSet;
import com.drive.drive_manager.simulator.engine.CardSets;
import com.drive.drive_manager.simulator.engine.EffectEngine;
import com.drive.drive_manager.simulator.engine.LinkWatch;
import com.drive.drive_manager.simulator.mission.MissionHooks;
import com.drive.drive_manager.simulator.rank.RankService;
import com.drive.drive_manager.simulator.replay.MatchHistory;
import com.drive.drive_manager.simulator.replay.MatchRecorder;
import com.drive.drive_manager.simulator.replay.MatchSetup;
import com.drive.drive_manager.simulator.replay.ReplayRooms;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.messaging.simp.SimpMessagingTemplate;
import org.springframework.messaging.simp.user.SimpUserRegistry;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;

import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import java.util.function.Supplier;


/**
 * The simulator's rooms: the entry point of the controllers, the bots and the tests. Each action goes through the
 * guards here (one at a time per room) to {@link ActionDispatcher}, and what it changed is then logged, counted and
 * recorded. The rooms are kept by {@link RoomRegistry}; who is in them is {@link RoomMembership}'s. The rules of the room
 * session (seats, decks, bots) are common with the game in the browser ({@link RoomSeats}, {@link DeckChoice},
 * {@link RoomBots}); this class and its helpers add Spring, Mongo, locks, scheduling, STOMP, missions, history and ranks.
 */
@Service
@OnRole({ServerRole.ALL, ServerRole.GAME})
public class RoomService implements RoomHost {

    /** The decks and the cards' metadata (none in tests, the bot's copies and replays: they never load a deck). */
    @Autowired(required = false) public DeckLoader decks;
    /** Missions, progression and the player's collection (none in tests: anything is played, nothing counted). */
    @Autowired(required = false) public MissionHooks hooks;
    /** The players' game history (none in tests); each game is recorded as it goes to be kept and played again. */
    @Autowired(required = false) MatchHistory history;
    /** The ranked ladder (none in tests): a ranked game against the bot is played at the owner's strength. */
    @Autowired(required = false) public RankService ranks;

    @Autowired(required = false)
    private SimpMessagingTemplate messagingTemplate;
    /** Who is connected and from how many tabs: each tab gets the room on its own (RoomMessages.toUser). */
    @Autowired(required = false)
    private SimpUserRegistry userRegistry;
    /** The players' icons and playmats, looked up when they join. */
    @Autowired(required = false) AvatarService avatarService;
    @Autowired(required = false) PlaymatService playmatService;
    /** The players' card backs (a preference kept with their account), looked up when they join. */
    @Autowired(required = false) PreferencesService preferencesService;
    /** Simulator actions count as someone using the site (a server that sleeps waits for nobody to be left). */
    @Autowired(required = false)
    private ActivityTracker activityTracker;

    /** The rival of a test room: its owner plays it (actions with "actAs"). */
    public static final String EDITOR_RIVAL = RoomEngine.EDITOR_RIVAL;

    private final RoomRegistry registry = new RoomRegistry();
    public final MatchRecorder recorder = new MatchRecorder();
    /** The rooms played against the bot, and when their bot moves. */
    public final BotRooms botRooms = new BotRooms(this);
    public final TestTimeline timeline = new TestTimeline(botRooms);
    private final ReplayRooms replays = new ReplayRooms();
    public final RoomMembership members = new RoomMembership(this, registry);
    private final RoomEngine engine = new RoomEngine(this);

    /** Every few seconds: closes rooms left empty and passes on the ownership of owners who left. */
    @Scheduled(fixedDelay = SimulatorLimits.SWEEP_INTERVAL_MS)
    public void sweepRooms() {
        pruneRooms();
        botRooms.wakeAll();
        long now = System.currentTimeMillis();
        for (GameRoom room : registry.snapshot()) {
            synchronized (room) {
                inRoom(room, () -> {
                    broadcast(room.getRoomId(), members.checkAbandoned(room, now));
                    broadcast(room.getRoomId(), members.checkOwner(room, now));
                });
            }
        }
    }

    /** A friendly online room nobody owns yet. */
    public GameRoom createRoom() {
        return createRoom(null);
    }

    /** The one who creates the room owns it. */
    public GameRoom createRoom(String ownerId) {
        return createRoom(ownerId, RoomOptions.ONLINE);
    }

    /** A room of the given kind; a test one (editor) comes with its rival, played by the owner; one against the bot, with the bot seated. */
    public GameRoom createRoom(String ownerId, RoomOptions options) {
        pruneRooms();
        GameRoom room = RoomSetup.newRoom(ownerId, options.editor(), options.ranked());
        RoomCards.open(room);
        registry.put(room);
        if (options.bot() && !options.editor()) inRoom(room, () -> botRooms.seat(room));
        return room;
    }

    public GameRoom getRoom(String roomId) {
        pruneRooms();
        return registry.get(roomId);
    }

    /** Rooms that can be listed to enter: open ones, newest first. */
    public List<GameRoom> openRooms() {
        pruneRooms();
        return registry.listed();
    }

    /** Rooms with someone connected: a server that sleeps does not go to sleep while there is a game. */
    public long activeRooms() {
        return registry.active();
    }

    private void pruneRooms() {
        // Its owner gone for good in the middle of a ranked game against the bot: lost, and kept as such
        registry.prune(r -> inRoom(r, () -> {
            RoomMembership.lostToTheBot(r);
            recorder.abandon(r, r.getHostId(), history);
        }));
        Set<String> open = registry.ids();
        botRooms.keepOnly(open);
        recorder.keepOnly(open);
        timeline.keepOnly(open);
        replays.keepOnly(open);
    }

    public void applyAndBroadcast(String roomId, String userId, GameAction action, boolean manual) {
        applyAndBroadcast(roomId, userId, action, manual, false);
    }

    /**
     * Applies an action and sends the room its update while still holding the room's lock: the update refers to
     * the room's live lists, so it is serialized before the next action can change them. {@code manual}: the player
     * may use the board's manual actions in an online game (a site editor); {@code admin}: they administer the
     * simulator (a bot may play their own side).
     */
    public void applyAndBroadcast(String roomId, String userId, GameAction action, boolean manual, boolean admin) {
        GameRoom lock = registry.get(roomId);
        // The bots' pace, at once even while a bot thinks with the room held; the board shows it and the next update has it
        if (lock != null && ActionType.SET_BOT_DELAY.is(action)) {
            broadcast(roomId, RoomBots.paceAtOnce(lock, userId, action));
            return;
        }
        if (lock == null) { broadcast(roomId, applyAction(roomId, userId, action, manual)); return; }
        synchronized (lock) {
            if (manual) lock.getManualPlayers().add(userId);
            else lock.getManualPlayers().remove(userId);
            if (admin) lock.getAdminPlayers().add(userId);
            else lock.getAdminPlayers().remove(userId);
            inRoom(lock, () -> broadcast(roomId, linkByLink(lock, userId, action, () -> applyAction(roomId, userId, action, manual))));
        }
        botRooms.wake(roomId);
    }

    /**
     * Runs `block` (an action of `actorId` on `room`, with the room held) sending the room, as each chain link leaves it
     * ({@code LINK_RESOLVED}), before the action's own update: the board plays each link's effects when it resolves.
     * Not while travelling in time (the test room's timeline plays moves again on the room).
     */
    public <T> T linkByLink(GameRoom room, String actorId, GameAction action, Supplier<T> block) {
        if (ActionType.TIME_STEP.is(action) || ActionType.SET_PAUSED.is(action)) return block.get();
        return LinkWatch.during(room, (r, event) -> {
            broadcast(r.getRoomId(), GameStateUpdate.chainStep(r, event, actorId));
            return kotlin.Unit.INSTANCE;
        }, block::get);
    }

    /** Runs `block` with the programmed cards the room plays with ({@link CardSets}). */
    private static void inRoom(GameRoom room, Runnable block) {
        CardSets.inRoom(room, () -> {
            block.run();
            return null;
        });
    }

    /** Each player gets their own view of the room (StateMask): nothing hidden from them leaves the server. */
    public void broadcast(String roomId, GameStateUpdate update) {
        RoomMessages.send(messagingTemplate, userRegistry, roomId, registry.get(roomId), update);
    }

    /** An action of the server itself or of a test: the manual actions are allowed. */
    public GameStateUpdate applyAction(String roomId, String userId, GameAction action) {
        return applyAction(roomId, userId, action, true);
    }

    public GameStateUpdate applyAction(String roomId, String userId, GameAction action, boolean manual) {
        if (activityTracker != null) activityTracker.touch();
        // One action at a time per room (the sweep below changes rooms too)
        GameRoom lock = registry.get(roomId);
        GameStateUpdate update;
        if (lock == null) update = apply(roomId, userId, action, manual);
        else synchronized (lock) { update = CardSets.inRoom(lock, () -> apply(roomId, userId, action, manual)); }
        // Errors go only to who caused them: tag them
        return RoomEngine.blamed(update, userId);
    }

    private GameStateUpdate apply(String roomId, String userId, GameAction action, boolean manual) {
        pruneRooms();
        GameRoom room = registry.get(roomId);
        if (room == null) return GameStateUpdate.error(roomId, SimMessages.ROOM_GONE);
        if (room.isReplay()) return replays.act(this, room, userId, action);
        RoomEngine.Applied who = engine.actor(room, userId, action);
        if (who.update() != null) return who.update();
        userId = who.actor();

        // Cards published since: the pre-room takes them (and a ranked bot whose deck they do not run, another one)
        if (RoomCards.inPreRoom(room, decks) && room.isRanked()) botRooms.nextRound(room, false);

        // What the action changes is counted for the players' missions and the activity log afterwards
        MissionHooks.Before before = MissionHooks.Before.of(room);
        GameRoom.RoomStatus statusBefore = before.status();

        GameStateUpdate update = engine.apply(room, userId, action, manual);
        if (update != null && update.getError() == null) {
            if (hooks != null) hooks.count(room, before);
            recorder.after(room, statusBefore, userId, action, manual, history);
            timeline.after(room, statusBefore, action);
        }
        return update;
    }

    public void recordLog(GameRoom room, GameStateUpdate update) {
        RoomEngine.recordLog(room, update, null);
    }

    // ------------------------------------------------------------------ RoomHost: what the rules ask of the server

    @Override
    public GameStateUpdate join(GameRoom room, String userId, GameAction action) {
        return members.join(room, userId, action);
    }

    @Override
    public GameStateUpdate leave(GameRoom room, String userId) {
        return members.leave(room, userId);
    }

    @Override
    public GameStateUpdate kick(GameRoom room, String userId, GameAction action) {
        return members.kick(room, userId, action);
    }

    @Override
    public GameStateUpdate close(GameRoom room, String userId) {
        return members.close(room, userId);
    }

    @Override
    public GameStateUpdate botSetting(ActionType type, GameRoom room, String userId, GameAction action) {
        GameStateUpdate refused = type == ActionType.SET_RANKED ? RoomDecks.rankedRefusal(this, room, action) : null;
        if (refused != null) return refused;
        return botRooms.setting(type, room, userId, action);
    }

    @Override
    public GameStateUpdate timeline(GameRoom room, String userId, GameAction action) {
        return timeline.handle(room, userId, action);
    }

    @Override
    public GameStateUpdate setDeck(GameRoom room, String userId, GameAction action) {
        return RoomDecks.setDeck(this, room, userId, action);
    }

    @Override
    public GameStateUpdate refreshCardMetadata(GameRoom room, String userId, GameAction action) {
        return RoomDecks.refreshCardMetadata(this, room, userId, action);
    }

    @Override
    public void nextRound(GameRoom room, boolean rematch) {
        // Back to the pre-room, the next action takes the latest cards (inPreRoom)
        if (rematch) RoomCards.forRematch(room, decks);
        botRooms.nextRound(room, rematch);
    }

    // ------------------------------------------------------------------ Sessions

    public void registerSession(String sessionId, String roomId, String userId) {
        if (sessionId == null) return;
        registry.registerSession(sessionId, roomId, userId);
        GameRoom room = registry.get(roomId);
        if (room == null) return;
        synchronized (room) { inRoom(room, () -> members.sessionOpened(room, userId)); }
    }

    /** Called from GameDisconnectListener when a STOMP session drops (browser closed, network lost). */
    public void handleSessionDisconnect(String sessionId) {
        String[] info = registry.dropSession(sessionId);
        if (info == null) return;
        GameRoom room = registry.get(info[0]);
        if (room == null) return;
        synchronized (room) { inRoom(room, () -> broadcast(room.getRoomId(), members.sessionDropped(room, info[1]))); }
    }

    // ------------------------------------------------------------------ Test rooms, replays and the bots' rooms

    /**
     * The owner of a room still waiting alone turns it into a test room: the rival's seat is taken by the side
     * they will also play. Returns the error, or null.
     */
    public String makeTestRoom(String roomId, String userId) {
        GameRoom room = registry.get(roomId);
        if (room == null) return SimMessages.ROOM_GONE;
        synchronized (room) {
            if (room.isEditor()) return null;
            GameStateUpdate update = members.toTestRoom(room, userId);
            if (update.getError() != null) return update.getError();
            inRoom(room, () -> broadcast(roomId, update));
        }
        return null;
    }

    /** A room to watch a kept game again, for its viewer (see ReplayRooms), played with those cards. */
    public GameRoom openReplay(String viewerId, MatchSetup setup, List<MatchRecorder.Played> actions, CardSet cards) {
        pruneRooms();
        GameRoom room = replays.open(viewerId, setup, actions, cards);
        registry.put(room);
        return room;
    }

    /** A room still open (no pruning first): for the bots, which run apart from the players' actions. */
    public GameRoom liveRoom(String roomId) {
        return registry.get(roomId);
    }

    /** A room copy the bot tries moves on (see {@link Sandbox}): kept here, apart from the real rooms, until dropped. */
    public void adopt(GameRoom copy) {
        registry.put(copy);
    }

    public void drop(String roomId) {
        registry.remove(roomId);
    }

    /** Plays the bot's moves right away until it has none (tests). Returns how many it made. */
    public int playBotNow(String roomId) {
        return botRooms.playNow(roomId);
    }
}
