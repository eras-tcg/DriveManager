package com.drive.drive_manager.simulator.actions

import kotlin.jvm.JvmStatic
import kotlin.math.max
import kotlin.math.min
import com.drive.drive_manager.simulator.actions.TurnActions.getPlayerDirection
import com.drive.drive_manager.simulator.bot.BotEdge
import com.drive.drive_manager.simulator.engine.GameRandom
import com.drive.drive_manager.simulator.replay.MatchSetup
import com.drive.drive_manager.simulator.room.ActionType
import com.drive.drive_manager.simulator.room.CardSlot
import com.drive.drive_manager.simulator.room.GameAction
import com.drive.drive_manager.simulator.room.GameRoom
import com.drive.drive_manager.simulator.room.GameStateUpdate
import com.drive.drive_manager.simulator.room.PlayerState
import com.drive.drive_manager.simulator.room.SimMessages

/** The room before and after a game: decks, starter, mulligan. */
object PreRoomActions {

    /** Rule 3.0.1: who starts; the other player gets the "ventaja del iniciador" (rule 6.2.1.4). */
    @JvmStatic
    fun setFirstPlayer(room: GameRoom, firstPlayerId: String?) {
        room.currentTurnUserId = firstPlayerId
        room.firstPlayerId = firstPlayerId
        room.firstTurn = true
        room.starterAdvantageUserId = room.getOpponentId(firstPlayerId)
    }

    @JvmStatic
    fun handleSetStarter(room: GameRoom, userId: String?, action: GameAction): GameStateUpdate {
        val player = room.getPlayer(userId) ?: return GameStateUpdate.notInRoom(room)
        if (room.status != GameRoom.RoomStatus.WAITING) return GameStateUpdate.error(room.roomId, SimMessages.GAME_STARTED)
        val cardId = action.getString("cardId")
        if (player.deck.none { c -> c.starter && c.cardId!! == cardId })
            return GameStateUpdate.error(room.roomId, "Esa carta no es un Iniciador de tu mazo")
        player.starterCardId = cardId
        player.ready = false
        return GameStateUpdate.from(room, ActionType.SET_STARTER, userId)
    }

    /** The host chooses who takes the first turn: a player or "random". Both confirm again. */
    @JvmStatic
    fun handleSetFirstPlayer(room: GameRoom, userId: String?, action: GameAction): GameStateUpdate {
        if (userId!! != room.hostId) return GameStateUpdate.error(room.roomId, "Solo el dueño de la sala elige quién empieza")
        if (room.ranked) return GameStateUpdate.error(room.roomId, "En una partida ranked quién empieza se sortea")
        if (room.status != GameRoom.RoomStatus.WAITING) return GameStateUpdate.error(room.roomId, SimMessages.GAME_STARTED)
        val choice = action.getString("choice")
        if (choice == null || ("random" != choice && !room.players.containsKey(choice)))
            return GameStateUpdate.error(room.roomId, SimMessages.PLAYER_NOT_FOUND)
        room.firstChoice = choice
        room.players.values.forEach { p -> p.ready = false }
        return GameStateUpdate.from(room, ActionType.SET_FIRST_PLAYER, userId)
    }

    /** A player confirms (or not) that they start; with both ready the game starts at the mulligan. */
    @JvmStatic
    fun handleSetReady(room: GameRoom, userId: String?, action: GameAction): GameStateUpdate {
        val player = room.getPlayer(userId) ?: return GameStateUpdate.notInRoom(room)
        if (room.status != GameRoom.RoomStatus.WAITING) return GameStateUpdate.error(room.roomId, SimMessages.GAME_STARTED)
        val ready = action.getBoolean("ready", true)
        if (ready && (player.deckId == null || player.starterCardId == null))
            return GameStateUpdate.error(room.roomId, "Elige un mazo con un Iniciador")
        if (room.editor && ready) {
            // The owner confirms for both sides
            val other = room.getPlayer(room.getOpponentId(userId))
            if (other == null || other.deckId == null || other.starterCardId == null)
                return GameStateUpdate.error(room.roomId, "Elige también el mazo del otro lado")
            other.ready = true
        }
        player.ready = ready
        val all = room.players.size == 2 && room.players.values.all { it.ready }
        if (all) startFromPreRoom(room)
        return GameStateUpdate.from(room, if (all) "START_GAME" else "SET_READY", userId)
    }

    /**
     * Starts the game from the pre-room choices: who goes first (rule 3.0.1), then each starter set aside and public
     * (rule 3.0.2). A deck with one Iniciador sets it aside at once; with several, its player chooses it in the game
     * (SELECTING_STARTER, [handleSelectStarter]). Once every starter is aside the decks are shuffled: the mulligan.
     */
    @JvmStatic
    fun startFromPreRoom(room: GameRoom) {
        startFromPreRoom(room, room.random!!.nextLong())
    }

    /**
     * The same, the game's chance starting from `seed`: how it starts is kept (MatchSetup) so the game can be
     * played again exactly.
     */
    @JvmStatic
    fun startFromPreRoom(room: GameRoom, seed: Long) {
        room.startSetup = MatchSetup.of(room, seed)
        room.random = GameRandom(seed)
        var first = room.firstChoice
        if (first == null || "random" == first || !room.players.containsKey(first)) {
            val ids: List<String> = ArrayList(room.players.keys)
            first = ids[room.random!!.nextInt(ids.size)]
        }
        setFirstPlayer(room, first)
        room.currentPhase = "MAIN"
        room.starterSelections.clear()
        room.mulliganReady.clear()
        for (player in room.players.values) {
            player.ready = false
            val starters = player.deck.filter { it.starter }
            // Only one Iniciador (in one or more copies): there is nothing to choose
            if (starters.map { it.cardId }.distinct().size == 1) takeStarter(room, player, starters[0])
        }
        room.status = GameRoom.RoomStatus.SELECTING_STARTER
        toMulliganOnceChosen(room)
    }

    /**
     * A game recorded before the starter was chosen in the game (no SELECT_STARTER in it): each starter still to choose is
     * the one chosen in the pre-room then (`starterCardId`, its first copy), as the game started; then the mulligan.
     */
    @JvmStatic
    fun setAsidePreRoomStarters(room: GameRoom) {
        if (room.status != GameRoom.RoomStatus.SELECTING_STARTER) return
        for (player in room.players.values) {
            if (starterSelections(room).containsKey(player.userId)) continue
            val starter = player.deck.firstOrNull { c -> c.starter && c.cardId == player.starterCardId }
                    ?: player.deck.firstOrNull { it.starter } ?: continue
            takeStarter(room, player, starter)
        }
        toMulliganOnceChosen(room)
    }

    /** The starter out of the deck, set aside: the player's choice. */
    private fun takeStarter(room: GameRoom, player: PlayerState, starter: CardSlot) {
        player.deck.remove(starter)
        setAside(player, starter)
        starterSelections(room)[player.userId] = starter.instanceId
    }

    /** Every player has their starter aside: the decks are shuffled and the mulligan starts. */
    private fun toMulliganOnceChosen(room: GameRoom) {
        if (room.starterSelections.size < room.players.size) return
        room.players.values.forEach { p -> GameRandom.shuffle(p.deck, room.random) }
        room.mulliganReady.clear()
        room.status = GameRoom.RoomStatus.MULLIGAN
    }

    /** Rule 3.0.2: the starter set aside and revealed, out of the table, until both players have kept their hand. */
    private fun setAside(player: PlayerState, starter: CardSlot) {
        starter.faceDown = false
        starter.x = null
        starter.y = null
        player.starterAside = starter
    }

    /**
     * Rule 3.0.6: the starter joins the hand (6 cards), at its end. A room that went into the mulligan before the starter
     * was set aside kept it on the field: it is taken from there.
     */
    private fun starterToHand(room: GameRoom, player: PlayerState) {
        val starterId = starterSelections(room)[player.userId]
        val starter = player.starterAside
                ?: player.field.firstOrNull { c -> c.instanceId!! == starterId }?.also { player.field.remove(it) }
                ?: return
        player.starterAside = null
        starter.x = null
        starter.y = null
        player.hand.add(starter)
    }

    /** The room's starter selections, as Java filled them: by possibly null ids. */
    @Suppress("UNCHECKED_CAST")
    private fun starterSelections(room: GameRoom): MutableMap<String?, String?> =
        room.starterSelections as MutableMap<String?, String?>

    @JvmStatic
    fun handleSelectStarter(room: GameRoom, userId: String?, action: GameAction): GameStateUpdate {
        if (room.status != GameRoom.RoomStatus.SELECTING_STARTER)
            return GameStateUpdate.error(room.roomId, "No estás eligiendo tu Iniciador")
        if (starterSelections(room).containsKey(userId))
            return GameStateUpdate.error(room.roomId, "Ya elegiste tu Iniciador")
        // By card (its first copy in the deck: the board offers one per card) or, as older boards sent it, by instance
        val cardId = action.getString("cardId")
        val instanceId = action.getString("instanceId")
        val player = room.getPlayer(userId) ?: return GameStateUpdate.notInRoom(room)
        val starter = player.deck
                .firstOrNull { c -> if (cardId != null) cardId == c.cardId && c.starter else instanceId == c.instanceId }
                ?: return GameStateUpdate.error(room.roomId, SimMessages.CARD_NOT_FOUND)
        if (!starter.starter) return GameStateUpdate.error(room.roomId, "Esa carta no es un Iniciador")
        takeStarter(room, player, starter)
        toMulliganOnceChosen(room)
        return GameStateUpdate.from(room, ActionType.SELECT_STARTER, userId)
    }

    @JvmStatic
    fun handleConfirmMulligan(room: GameRoom, userId: String?, action: GameAction): GameStateUpdate {
        if (room.status != GameRoom.RoomStatus.MULLIGAN)
            return GameStateUpdate.error(room.roomId, "No estás en mulligán")
        if (mulliganReady(room).contains(userId))
            return GameStateUpdate.error(room.roomId, "Ya confirmaste el mulligán")
        val player = room.getPlayer(userId) ?: return GameStateUpdate.notInRoom(room)
        val payload = action.payload
        @Suppress("UNCHECKED_CAST")
        val toBottom: List<String?>? = if (payload != null && payload.containsKey("toBottom"))
            payload["toBottom"] as List<String?>?
        else
            emptyList()
        val topN = min(5, player.deck.size)
        val top5: List<CardSlot> = ArrayList(player.deck.subList(0, topN))
        player.deck.subList(0, topN).clear()
        val toBottomCards = top5.filter { c -> toBottom!!.contains(c.instanceId) }
        val keepCards = top5.filter { c -> !toBottom!!.contains(c.instanceId) }
        player.deck.addAll(toBottomCards)
        keepCards.forEach { c -> c.faceDown = false }
        player.hand.addAll(keepCards)
        while (player.hand.size < 5 && !player.deck.isEmpty()) {
            val drawn = player.deck.removeAt(0)
            drawn.faceDown = false
            player.hand.add(drawn)
        }
        GameRandom.shuffle(player.deck, room.random)
        val lifeCount = min(6, player.deck.size)
        for (i in 0 until lifeCount) {
            val c = player.deck.removeAt(0)
            c.faceDown = true
            player.lifeStack.add(c)
        }
        mulliganReady(room).add(userId)
        if (room.mulliganReady.size >= room.players.size) {
            // Both kept their hand: the starters join them (rule 3.0.6), both at once
            room.players.values.forEach { p -> starterToHand(room, p) }
            room.status = GameRoom.RoomStatus.IN_PROGRESS
            val firstId = room.currentTurnUserId
            val first = room.getPlayer(firstId)
            if (first != null) {
                first.turnsStarted = 1
                val count = BotEdge.marcador(room, first, 1)
                first.resourceCount = count
                val dir = getPlayerDirection(room, firstId)
                room.sharedCounter = max(-10, min(10, room.sharedCounter + count * dir))
            }
        }
        return GameStateUpdate.from(room, ActionType.CONFIRM_MULLIGAN, userId)
    }

    /** The room's mulligan confirmations, as Java filled them: by a possibly null id. */
    @Suppress("UNCHECKED_CAST")
    private fun mulliganReady(room: GameRoom): MutableSet<String?> = room.mulliganReady as MutableSet<String?>

    @JvmStatic
    fun handleStartGame(room: GameRoom, userId: String?, action: GameAction): GameStateUpdate {
        if (userId!! != room.hostId)
            return GameStateUpdate.error(room.roomId, "Solo el host puede iniciar")
        if (room.status != GameRoom.RoomStatus.WAITING || room.players.size < 2)
            return GameStateUpdate.error(room.roomId, "No se puede iniciar aún")
        var firstPlayerId = action.getString("firstPlayerId")
        if (firstPlayerId == null || "random" == firstPlayerId) {
            val ids: List<String> = ArrayList(room.players.keys)
            firstPlayerId = ids[room.random!!.nextInt(ids.size)]
        }
        if (!room.players.containsKey(firstPlayerId))
            return GameStateUpdate.error(room.roomId, SimMessages.PLAYER_NOT_FOUND)
        setFirstPlayer(room, firstPlayerId)
        room.currentPhase = "MAIN"
        room.starterSelections.clear()
        room.mulliganReady.clear()
        // The older start (starters chosen by hand) is not recorded: it cannot be played again from a MatchSetup
        room.startSetup = null
        room.status = GameRoom.RoomStatus.SELECTING_STARTER
        return GameStateUpdate.from(room, ActionType.START_GAME, userId)
    }

    @JvmStatic
    fun deepCopySlots(slots: List<CardSlot>?): MutableList<CardSlot> {
        return slots!!.mapTo(ArrayList<CardSlot>()) { s ->
            val c = CardSlot()
            c.instanceId = s.instanceId
            c.cardId = s.cardId
            c.imageUrl = s.imageUrl
            c.cardName = s.cardName
            c.cardType = s.cardType
            c.strength = s.strength
            c.specialSummonKind = s.specialSummonKind
            c.starter = s.starter
            c.cost = s.cost
            c.setLevel(s.getPrintedLevel())
            c.continuousLevel = s.continuousLevel
            c.colors = ArrayList(s.colors!!)
            c.classes = ArrayList(s.classes!!)
            c.specialCost = s.specialCost
            c.requirement = s.requirement
            c.keywords = ArrayList(s.keywords!!)
            c.inheritKeywords = ArrayList(s.inheritKeywords!!)
            c.unprogrammed = s.unprogrammed
            c.mentions = ArrayList(s.mentions!!)
            c.finish = s.finish
            c.alt = s.alt
            c.altArtUrls = if (s.altArtUrls == null) HashMap() else HashMap(s.altArtUrls!!)
            c.arrows = if (s.arrows == null) ArrayList() else ArrayList(s.arrows!!)
            c.enlace = s.enlace
            c.faceDown = true
            c
        }
    }
}
