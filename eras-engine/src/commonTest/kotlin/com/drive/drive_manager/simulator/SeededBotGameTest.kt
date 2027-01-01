package com.drive.drive_manager.simulator

import com.drive.drive_manager.simulator.room.GameRoom
import kotlin.test.Test
import kotlin.test.assertEquals

/**
 * Whole bot-against-bot games from a seed, through the core, with the cards of the build's bundle: they reach their end, and
 * their fingerprint ([GameFingerprint]: the final state, the history and the actions) is the same on the JVM and on
 * JavaScript (this test runs on both, against the same expected sums).
 */
class SeededBotGameTest {

    @Test
    fun st1AgainstSt2() = check("st1", "st2", 11, EXPECTED.getValue("st1-st2-11"))

    @Test
    fun st2AgainstSt3() = check("st2", "st3", 3, EXPECTED.getValue("st2-st3-3"))

    /** With answers the rules refuse on the way (the bot tries again). */
    @Test
    fun st1AgainstSt3() = check("st1", "st3", 2, EXPECTED.getValue("st1-st3-2"))

    @Test
    fun st4AgainstSt1() = check("st4", "st1", 1, EXPECTED.getValue("st4-st1-1"))

    /**
     * Seeds where the heuristic bot, asked for both seats, sent an answer the rules refused again and again ("Sus niveles
     * deben sumar 2 o menos") until 3000 actions: a refused answer is never sent twice now (BotPlayer).
     */
    @Test
    fun st3AgainstSt4Seed2() = check("st3", "st4", 2, EXPECTED.getValue("st3-st4-2"))

    @Test
    fun st3AgainstSt4Seed3() = check("st3", "st4", 3, EXPECTED.getValue("st3-st4-3"))

    @Test
    fun st3AgainstSt4Seed5() = check("st3", "st4", 5, EXPECTED.getValue("st3-st4-5"))

    /** The server's bot (look-ahead) on both sides, its time counted in clock readings: the same game on both platforms. */
    @Test
    fun lookaheadSt1AgainstSt2() = check("st1", "st2", 4, EXPECTED.getValue("lookahead-st1-st2-4"), lookahead = true)

    @Test
    fun lookaheadSt4AgainstSt3() = check("st4", "st3", 6, EXPECTED.getValue("lookahead-st4-st3-6"), lookahead = true)

    private fun check(host: String, guest: String, seed: Long, expected: String, lookahead: Boolean = false) {
        val game = if (lookahead) SeededBotGame.playLookahead(host, guest, seed) else SeededBotGame.play(host, guest, seed)
        println("${if (lookahead) "lookahead-" else ""}$host-$guest-$seed: ${game.log.size} actions, ${game.room.status}, winner ${game.room.winnerId}, fingerprint ${game.fingerprint}")
        assertEquals(GameRoom.RoomStatus.POST_GAME, game.room.status, "the game ends; its last actions: " + game.log.takeLast(12).joinToString("\n"))
        assertEquals(expected, game.fingerprint, "$host-$guest-$seed")
    }

    companion object {
        /**
         * Taken on the JVM; JavaScript must give the same. 2026-11-29: st1-st2-11, st2-st3-3 and lookahead-st1-st2-4 have a
         * deck with several Iniciadores, so their bot chooses its starter in the game (one SELECT_STARTER more, and the
         * room's version one higher); the final state and the history are the same as before.
         * Merged with the removal of Celeridad: the six games with a single Iniciador per deck keep Celeridad's sums;
         * st2-st3-3 takes both changes; st1-st2-11 and lookahead-st1-st2-4 did not change with Celeridad.
         * 2026-11-29, the end phase in rounds (designer): when something was chained in the end phase, another round
         * follows (one TURN_END more, "vuelta 2", in the history). st4-st1-1, st3-st4-3 and st3-st4-5 (ST4 has Ballesta
         * Montada, Rey Franco…) play the same actions to the same winner; only that history line and the ids after it
         * changed. lookahead-st4-st3-6 plays otherwise from there (154 actions, not 159) to the same winner.
         * Later that day, without the general guard: the end-of-turn effects are "una vez por turno" by their own limit.
         * st4-st1-1, st3-st4-5 and lookahead-st4-st3-6 play the same actions, history and winner; only the room's id counter
         * (idSeq) moved: an effect its limit stops is still made (and given an id) before it is left out, as any limited one.
         * 2026-12-13, st2-st3-3 (approved by the owner): "puedes A para B" in a resolution is not offered when B cannot be done
         * (designer ruling). Huevo De Dragón's "envía esta carta activa a tu descarte para invocar 1 [dragón] nivel 1 de tus
         * tributos" was sent to the discard with nothing to summon; now the bot keeps it and uses it later to summon Flamagón,
         * and the game plays otherwise from there.
         * 2027-01-01, the cards follow their current text: the inherited effects of Saildreik, Ddraig and Flamagón are "una vez
         * por turno". Each game found by putting each changed card back on its own.
         * st1-st2-11 (Saildreik alone): at action 107 Dragón Carmesí, reactivated, ends its second attack of the turn, and the
         * inherited "Al Final Del Ataque" no longer destroys Arc-xioma (eventSeq 267, not 268); 153 actions, not 138, to
         * the other winner.
         * lookahead-st1-st2-4 (Ddraig and Flamagón): at action 41 the bot blocks Carmesí's first attack. Carmesí
         * is active again, but it spent Ddraig's effect on Arc-xioma: the look-ahead foresees no second one and the bot blocks
         * with Flureteus, not with Zula. Later Wyverno De Pantano does not take a second card in the turn with Flamagón's.
         * 143 actions, not 137, to the same winner.
         */
        val EXPECTED = mapOf(
            "st1-st2-11" to "2ca1ba719b9b1668",
            "st2-st3-3" to "6a8a783c98e4d319",
            "st1-st3-2" to "f8666a38d52b5d70",
            "st4-st1-1" to "ee66e8ef2e1274c8",
            "st3-st4-2" to "74055e19538b6b46",
            "st3-st4-3" to "b9ed26777d518c77",
            "st3-st4-5" to "92f100a77b5be888",
            "lookahead-st1-st2-4" to "5c08f04e7cc82e63",
            "lookahead-st4-st3-6" to "143a1b89ac2e8a72",
        )
    }
}
