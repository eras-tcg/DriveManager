package com.drive.drive_manager.simulator.engine

import kotlin.jvm.JvmStatic
import com.drive.drive_manager.simulator.engine.Chain.advance
import com.drive.drive_manager.simulator.engine.EffectEngine.inFrontLine
import com.drive.drive_manager.simulator.engine.EffectEngine.keywordLevel
import com.drive.drive_manager.simulator.engine.EffectEngine.name
import com.drive.drive_manager.simulator.engine.EffectEngine.reactivable
import com.drive.drive_manager.simulator.engine.EffectEngine.record
import com.drive.drive_manager.simulator.engine.EffectEngine.rulesPrompt
import com.drive.drive_manager.simulator.engine.EffectStep.*
import com.drive.drive_manager.simulator.room.GameRoom

/** The start and the end of a turn (rule 8) as the engine sees them: moving up to the Línea frontal and the turn's own triggers. */
object TurnRules {

    // ------------------------------------------------------------------ Línea frontal

    /**
     * Rules 8.1.0.4 and 8.3.0.3: at the start of the turn and in the end phase the active player may move any of
     * their creatures from the Retaguardia to the Línea frontal, all in one action. Asks only if there are some.
     */
    @JvmStatic
    fun offerAdvance(room: GameRoom, userId: String?, startOfTurn: Boolean) {
        val player = room.getPlayer(userId)
        if (player == null || room.status != GameRoom.RoomStatus.IN_PROGRESS || room.prompt != null) return
        val back = player.field.filter { c -> "creature" == c.cardType && !inFrontLine(c) }
        if (back.isEmpty()) return
        val title = if (startOfTurn) "Inicio de turno" else "Final de turno"
        rulesPrompt(room, userId, PromptPurpose.ADVANCE.id(), "$title · Línea frontal",
                "Elige las criaturas de tu retaguardia que suben a la línea frontal (todas a la vez), o ninguna.",
                "A la línea frontal", back, back)
        room.prompt!!.max = back.size
    }

    /**
     * Rule 8.1: the start of the turn, after the gems, the draw and the reactivation: records it (start-of-turn
     * triggers), offers the move up to the Línea frontal and lets pending effects resolve.
     */
    @JvmStatic
    fun turnStarted(room: GameRoom, playerId: String?) {
        val player = room.getPlayer(playerId) ?: return
        // Enlace: the player's formations are undone at the start of their turn (they may form them again)
        Formations.disband(room, player)
        record(room, GameEvent.TURN_START, playerId, null, null, null, null, null, "Inicio del turno de " + player.username)
        // Reactivar: "al inicio del turno oponente: reactiva esta carta" (the cards of the player whose turn it is not;
        // designer ruling 2026-11-10)
        for (p in room.players.values) {
            if (p.userId == playerId) continue
            for (c in p.field) {
                // A structure with Reactivar too (Geo Vigilante), not only a creature
                val exhausted = reactivable(c) || ("creature" != c.cardType && c.tapped)
                if (exhausted && keywordLevel(c, "Reactivar") != null) {
                    c.tapped = false
                    record(room, GameEvent.UNTAP, p.userId, c, null, null, null, frozenMapOf<String, Any?>("keyword", "Reactivar"),
                            name(c) + " se reactiva (Reactivar)")
                }
            }
        }
        offerAdvance(room, playerId, true)
        advance(room)
    }

    // ------------------------------------------------------------------ End phase (rule 8.3)

    /** An effect was chained during the end phase's current round: once it is all resolved, another round follows. */
    const val END_PHASE_CHAINED = "endPhase:chained"

    /** The player chose to chain the regular end-of-turn effects (no delayed one joins that chain). */
    const val END_PHASE_REGULARS = "endPhase:regulars"

    /** A player passed in the end phase's choice ([endPhaseChoice]): "endPhase:passed|<userId>". */
    const val END_PHASE_PASSED = "endPhase:passed|"

    /** Both players passed: what is pending (the delayed effects) must be done now. */
    const val END_PHASE_FORCED = "endPhase:forced"

    /** The option of the end phase's choice that chains the regular end-of-turn effects. */
    const val REGULAR_EFFECTS = "regular"

    /** The end phase's current round. */
    const val END_PHASE_ROUND = "endPhase:round="

    /** A safety net, not a rule: an end phase that would go on forever (a card without its limit) ends after this many rounds. */
    const val MAX_END_PHASE_ROUNDS = 20

    /**
     * Rule 8.3: the end phase, after the Contador: offers the move up to the Línea frontal and records it; its first round of
     * end-of-turn triggers resolves once the move up is answered (see [endPhaseOver] for the next rounds).
     */
    @JvmStatic
    fun turnEnding(room: GameRoom, playerId: String?) {
        val player = room.getPlayer(playerId) ?: return
        record(room, GameEvent.TURN_END, playerId, null, null, null, null, null, "Final del turno de " + player.username)
        offerAdvance(room, playerId, false)
        advance(room)
    }

    /**
     * The end phase goes in rounds (designer, 2026-11-29). In each round the active player chains their mandatory end-of-turn
     * effects, then the opponent theirs, then the active player may chain their optional ones and the opponent theirs
     * (rule 11.7.0.5), and the chain resolves. When something was chained in a round, once it is all resolved (its combat
     * included) another round asks again for the end-of-turn effects still to activate; the phase ends with a round that
     * chains nothing. What stops an effect from triggering again is its own limit ("una vez por turno", designer 2026-11-29).
     *
     * Called when the engine is idle in the end phase.
     *
     * @return true when the end phase is over (the turn passes); false while a new round waits for a player
     */
    @JvmStatic
    fun endPhaseOver(room: GameRoom): Boolean {
        while (room.status == GameRoom.RoomStatus.IN_PROGRESS && !room.isEngineBusy()) {
            if (!room.usedThisTurn.remove(END_PHASE_CHAINED)) return true
            val last = room.usedThisTurn.firstOrNull { it.startsWith(END_PHASE_ROUND) }
            val round = (last?.substring(END_PHASE_ROUND.length)?.toInt() ?: 1) + 1
            if (last != null) room.usedThisTurn.remove(last)
            val player = room.getPlayer(room.currentTurnUserId) ?: return true
            if (round > MAX_END_PHASE_ROUNDS) {
                EffectEngine.log(room, "La fase final se cierra: llegó a $MAX_END_PHASE_ROUNDS vueltas de efectos de fin de turno", null)
                return true
            }
            room.usedThisTurn.add(END_PHASE_ROUND + round)
            record(room, GameEvent.TURN_END, player.userId, null, null, null, null, frozenMapOf<String, Any?>("round", round),
                "Final del turno de " + player.username + " (vuelta " + round + "): se revisan los efectos de fin de turno que quedan")
            advance(room)
        }
        // Waiting for a player (a prompt, the chain, a combat); a game that ended goes on as before
        return room.status != GameRoom.RoomStatus.IN_PROGRESS
    }

    /**
     * The end phase with delayed effects pending (designer, 2026-11-29, as in Yu-Gi-Oh): whenever nothing is open, the turn
     * player chooses to apply one of their delayed effects (it resolves alone), to chain the regular end-of-turn effects
     * (in the order of rule 11.7.0.5: the mandatory ones first) or to pass; then the opponent, the same. A delayed effect is
     * always mandatory (it was activated before): once both pass, the delayed effects pending are applied, the turn player's
     * first. After anything is done the turn player chooses first again.
     *
     * @return true when it asked a player or changed what comes next (the engine looks again); false to go on as usual
     */
    @JvmStatic
    fun endPhaseChoice(room: GameRoom): Boolean {
        val queue = room.triggerQueue
        val delayed = queue.filter { it.delayed }
        val regulars = queue.filter { !it.delayed }
        val used = room.usedThisTurn
        if (delayed.isEmpty()) {
            used.remove(END_PHASE_REGULARS)
            return false
        }
        // A delayed effect chosen: it goes now, alone
        if (queue[0].delayed && queue[0].ordered) return false
        if (used.contains(END_PHASE_REGULARS)) {
            if (regulars.isNotEmpty()) {
                // The chain of the regular ones is being opened: they come first, in their order
                queue.removeAll(regulars)
                queue.addAll(0, regulars)
                return false
            }
            used.remove(END_PHASE_REGULARS)
        }
        val active = room.currentTurnUserId
        val forced = used.contains(END_PHASE_FORCED)
        for (playerId in listOf(active, room.getOpponentId(active))) {
            if (playerId == null || (!forced && used.contains(END_PHASE_PASSED + playerId))) continue
            val mine = delayed.filter { it.controllerId == playerId }
            if (mine.isEmpty()) {
                // Nothing delayed of theirs: the regular effects are chained (theirs and the rival's), or they pass
                if (regulars.isNotEmpty()) {
                    used.add(END_PHASE_REGULARS)
                    return true
                }
                if (!forced) used.add(END_PHASE_PASSED + playerId)
                continue
            }
            val canPass = !forced && (regulars.isNotEmpty() || delayed.any { it.controllerId != playerId })
            if (!canPass && regulars.isEmpty() && mine.size == 1 && !room.confirmMandatory) {
                apply(room, mine[0])
                return true
            }
            ask(room, playerId, mine, regulars, canPass)
            return true
        }
        // Both passed: the delayed effects pending are done now
        used.add(END_PHASE_FORCED)
        return true
    }

    /** The delayed effect chosen goes to the head of the queue and is chained alone. */
    @JvmStatic
    fun apply(room: GameRoom, e: PendingEffect) {
        room.triggerQueue.remove(e)
        e.ordered = true
        e.confirmed = true
        room.triggerQueue.add(0, e)
    }

    private fun ask(room: GameRoom, playerId: String?, mine: List<PendingEffect>, regulars: List<PendingEffect>, canPass: Boolean) {
        val sources = Chain.sources(room, mine)
        val options = if (regulars.isEmpty()) "" else ", o encadenar los efectos de fin de turno"
        rulesPrompt(room, playerId, PromptPurpose.END_PHASE_CHOICE.id(), "Fase final · Efectos diferidos",
            "Elige un efecto diferido para aplicarlo (se resuelve solo)" + options +
                    (if (canPass) ". También puedes pasar: cuando los dos pasen, los diferidos se aplican igual." else "."),
            "Resolver", sources, sources)
        val prompt = room.prompt!!
        Chain.offerEffects(room, prompt, mine)
        if (regulars.isNotEmpty()) {
            prompt.effects = prompt.effects!! + Prompt.OfferedEffect(REGULAR_EFFECTS, null, "Efectos de fin de turno", "Cadena",
                regulars.joinToString(" · ") { it.sourceName + " (" + it.label + ")" }, null, null, false)
        }
        prompt.min = if (canPass) 0 else 1
        prompt.max = 1
    }
}
