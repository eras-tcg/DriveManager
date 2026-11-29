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

    /** An effect that was already chained in this end phase: it does not trigger again on a later round's "al final del turno". */
    const val END_PHASE_DONE = "endPhase:done|"

    /** The end phase's current round. */
    const val END_PHASE_ROUND = "endPhase:round="

    /** A safety stop: an end phase that would go on forever ends after this many rounds. */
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
     * chains nothing. An effect chained in an earlier round of this end phase does not trigger again.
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

    /** The key [END_PHASE_DONE] marks an effect of a card with (the card while it stays on the field, rule 11.8). */
    @JvmStatic
    fun endPhaseKey(controllerId: String?, sourceInstanceId: String?, sourceFieldSeq: Long, scriptId: String?): String {
        return END_PHASE_DONE + controllerId + "|" + sourceInstanceId + "@" + sourceFieldSeq + "|" + scriptId
    }
}
