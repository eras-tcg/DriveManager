package com.eras.engine.local

import com.drive.drive_manager.simulator.TestCards
import com.drive.drive_manager.simulator.TestFiles
import com.drive.drive_manager.simulator.platform.Platform
import com.drive.drive_manager.simulator.room.GameRoom
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

/**
 * A [LocalMatch] played from a seed sends the same messages on the JVM and on JavaScript (this test runs on both,
 * against the same sums of every message of each game), and behaves as the server towards a refused, an unreadable
 * or a silent action. (That each message is the server's own, byte for byte, is drive_manager's LocalMatchParityTest.)
 */
class LocalMatchTest {

    @Test
    fun st1MirrorSeed1() = check("st1", null, 1, null)

    @Test
    fun st2AgainstSt3Seed2() = check("st2", "st3", 2, null)

    @Test
    fun st4AgainstSt1Seed3WithARefusedAction() = check("st4", "st1", 3, null, illegal = true)

    @Test
    fun st3AgainstSt4Seed5NormalBot() = check("st3", "st4", 5, "normal")

    private fun check(deck: String, botDeck: String?, seed: Long, level: String?, illegal: Boolean = false) {
        val name = "$deck-${botDeck ?: deck}-$seed-${level ?: "easy"}"
        val game = LocalGames.play(deck, botDeck, seed, level ?: "easy", illegal)
        println("$name: ${game.messages.size} messages, ${game.sent.size} sent (${game.refused} refused), ${game.status}, digest ${game.digest}")
        TestFiles.dump("$name.txt", game.messages.joinToString("\n"))
        assertNull(game.match.lastError())
        assertEquals(GameRoom.RoomStatus.POST_GAME, game.status, "the game ends")
        // The game's own messages are what they always were; the links' updates come on top of them
        assertEquals(EXPECTED[name], game.gameDigest, name)
        println("$name: ${game.linkUpdates} link updates, digest with them ${game.digest}")
        assertEquals(EXPECTED_WITH_LINKS[name], game.digest, name)
        // What an offline game claims: the same on both platforms, without the clock's times
        val result = game.match.result()
        println("$name result: $result")
        assertEquals(EXPECTED_RESULT[name], result, name)
    }

    @Test
    fun theDigestLeavesTheClockOut() {
        TestCards.install()
        fun play(time: String): String {
            val match = LocalMatch(LocalGames.config(4).replace("\"time\":0", "\"time\":$time"))
            match.send(LocalGames.body("JOIN_ROOM", mapOf("username" to "Ana")))
            match.send(LocalGames.body("SET_DECK", mapOf("deckId" to "deck-st1")))
            match.playBot()
            match.send(LocalGames.body("SET_READY", mapOf("ready" to true)))
            match.playBot()
            return match.result()
        }
        val early = play("1000")
        assertEquals(early, play("1767225600000"))
        assertTrue(early.contains("\"gamesEnded\":0"), early)
    }

    @Test
    fun aRefusedActionIsAnErrorToThePlayerAlone() {
        TestCards.install()
        val match = LocalMatch(LocalGames.config(9))
        assertEquals(1, match.send(LocalGames.body("JOIN_ROOM", mapOf("username" to "Ana"))).size)
        val refused = match.send(LocalGames.body("END_TURN", mapOf()))
        assertEquals(1, refused.size)
        assertTrue(refused[0].startsWith("{\"activatable\":null,\"actorId\":\"local-player\","), refused[0])
        assertTrue(refused[0].contains("\"error\":\""), refused[0])
        assertTrue(refused[0].contains("\"players\":null"), "an error carries no room: " + refused[0])
    }

    @Test
    fun anUnreadableBodySendsNothing() {
        TestCards.install()
        val match = LocalMatch(LocalGames.config(9))
        assertEquals(0, match.send("not json").size)
        assertNotNull(match.lastError())
        assertEquals(0, match.send("{\"type\":\"END_TURN\",\"payload\":[1]}").size)
        assertEquals(0, match.send("[]").size)
        assertEquals(1, match.send(LocalGames.body("JOIN_ROOM", mapOf("username" to "Ana"))).size)
        assertNull(match.lastError())
    }

    @Test
    fun theBotsPaceSendsNothingAndShowsInTheNextUpdate() {
        TestCards.install()
        val match = LocalMatch(LocalGames.config(9))
        match.send(LocalGames.body("JOIN_ROOM", mapOf("username" to "Ana")))
        assertEquals(0, match.send(LocalGames.body("SET_BOT_DELAY", mapOf("ms" to 250))).size)
        assertEquals(250, match.botPauseMs())
        val next = match.send(LocalGames.body("SET_DECK", mapOf("deckId" to "deck-st1")))
        assertTrue(next.single().contains("\"botDelayMs\":250"))
        // The bot mirrors the deck and confirms it is ready
        val bot = match.step()!!
        assertTrue(bot.single().contains("\"event\":\"SET_READY\",") && bot.single().contains("\"actorId\":\"bot\""), bot.single())
        assertNull(match.step())
    }

    @Test
    fun actionsAreReadAsJacksonReadsThem() {
        val a = ActionJson.read("""{"type":"NORMAL_SUMMON","payload":{"instanceId":"c1","x":12.5,"y":75,"n":3000000000,"l":[1,"a",null],"o":{"k":true}},"extra":1}""")
        assertEquals("NORMAL_SUMMON", a.type)
        val p = a.payload!!
        assertEquals(12.5, p["x"])
        assertEquals(75, p["y"])
        assertEquals(3000000000L, p["n"])
        assertEquals(listOf(1, "a", null), p["l"])
        assertEquals(mapOf("k" to true), p["o"])
        assertNull(ActionJson.read("""{"type":"END_TURN"}""").payload)
    }

    @Test
    fun aTestRoomIsPlayedByItsOwnerOnBothSidesWithNoBot() {
        TestCards.install()
        val match = LocalMatch(LocalGames.config(11, ""","editor":true"""))
        val join = match.send(LocalGames.body("JOIN_ROOM", mapOf("username" to "Ana"))).single()
        assertTrue(join.contains("\"editor\":true") && join.contains("\"editor-rival\""), join)
        match.send(LocalGames.body("SET_DECK", mapOf("deckId" to "deck-st1")))
        // The owner chooses the rival's deck too (actAs), and confirms for both sides: the game starts
        match.send(LocalGames.body("SET_DECK", mapOf("deckId" to "deck-st2", "actAs" to "editor-rival")))
        val start = match.send(LocalGames.body("SET_READY", mapOf("ready" to true))).single()
        assertTrue(start.contains("\"event\":\"START_GAME\""), start)
        // No bot: nothing moves by itself. ST1 has one Iniciador (set aside at once); ST2 several: the owner chooses it
        assertNull(match.step())
        assertEquals(GameRoom.RoomStatus.SELECTING_STARTER, match.room.room.status)
        val starter = match.room.room.players.getValue("editor-rival").deck.first { it.starter }.cardId!!
        match.send(LocalGames.body("SELECT_STARTER", mapOf("cardId" to starter, "actAs" to "editor-rival")))
        assertEquals(GameRoom.RoomStatus.MULLIGAN, match.room.room.status)
        assertEquals(starter, match.room.room.players.getValue("editor-rival").starterAside!!.cardId)
    }

    @Test
    fun doublesAreWrittenAsJavaWritesThem() {
        val cases = mapOf(
            50.0 to "50.0", 75.0 to "75.0", 12.5 to "12.5", 0.1 to "0.1", 0.001 to "0.001", 1.0E-4 to "1.0E-4",
            1.0E7 to "1.0E7", 9999999.0 to "9999999.0", 123456.789 to "123456.789", 1.0 / 3 to "0.3333333333333333",
            -2.5 to "-2.5", -0.0 to "-0.0", 0.0 to "0.0", 2.5E10 to "2.5E10", 1.2345E-7 to "1.2345E-7", 1.0E21 to "1.0E21",
            100.0 to "100.0", 0.30000000000000004 to "0.30000000000000004",
        )
        for ((value, text) in cases) assertEquals(text, Platform.doubleText(value), "$value")
    }

    companion object {
        /**
         * 2027-01-01, the three maps for st2-st3-2: the cards follow their current text, and the effect Ddraig gives is "una vez
         * por turno". The first message that changes is the 78th: the bot attacks with Buratán, not with Bajmut Pútrido
         * (`combat.attackerId`). It is the first decision whose look-ahead meets the limit: Dragón Volcánico (Ddraig as
         * Recurso) attacks, reactivates by its own effect and attacks again, and Ddraig's no longer destroys a second
         * creature. The texts of Ddraig's and Flamagón's effects in the prompts change too («una vez por turno: …»).
         *
         * 2026-12-13, EXPECTED and EXPECTED_WITH_LINKS for st1-st1-1, st2-st3-2 and st4-st1-3 (approved by the owner): a TAP event's data names the card
         * whose effect exhausted ("byCard", as a TRIBUTE's already did) and marks an exhaust paid as a cost ("byCost": not
         * "agotada por efecto", designer ruling). Compared message by message with the keys byCard, byEffect and byCost left
         * out, the games are the same, byte for byte, to the same winner; EXPECTED_RESULT did not change.
         *
         * 2026-11-29, the end phase in rounds (designer), the three maps for st4-st1-3 and st3-st4-5: when something was
         * chained in the end phase, another round follows (one TURN_END more, "vuelta 2"). In st4-st1-3 the first message that
         * changed is the end of Ana's turn after her Ballesta Montada attacked: only that line was added; the bot plays
         * otherwise from there (337 messages, not 360) to the same winner in 16 turns, not 15. st3-st4-5 keeps its 222 messages,
         * its winner and its 14 turns (EXPECTED_RESULT: only the final state's digest).
         *
         * 2026-11-29, merged with the removal of Celeridad (chore/quitar-celeridad): st2-st3-2, st4-st1-3 and st3-st4-5
         * take both changes (each one moved them by itself; together they give new sums); st1-st1-1 has no card that had
         * Celeridad and keeps the sums of the starter's change. EXPECTED_RESULT is the same as with the starter's change.
         *
         * 2026-11-29 (later), EXPECTED and EXPECTED_WITH_LINKS: the starter is chosen in the game (SELECTING_STARTER) when
         * a deck has several Iniciadores (ST2, ST7: the bot chooses its own), and a player's view leaves out the rival's
         * deck list (it showed their Iniciador in the pre-room; the seat shows the deck's cover now). Compared message by
         * message without the rival's deck list, only the pre-room's start, the choice and the mulligan changed; every
         * later message is the same. EXPECTED_RESULT: only st2-st3-2's digest, by the room's version (the bot's
         * SELECT_STARTER is one action more); the same winner, reason and turns.
         *
         * 2026-11-29, EXPECTED and EXPECTED_WITH_LINKS: during the mulligan each starter is set aside (starterAside), off the
         * table, and both join the hands once both players kept theirs (rule 3.0.2 and 3.0.6). Only the two mulligan
         * messages of each game changed (the starters out of `field`, in `starterAside`; the bot's hand of 5 while it waits
         * for the player's); every later message is the same, byte for byte, and EXPECTED_RESULT did not change.
         *
         * 2026-11-20, EXPECTED and EXPECTED_WITH_LINKS: the list of bots sent with the room's state before the game
         * (botChoices) has the three levels and "guiado" only (the earlier models to try were taken out of models.txt).
         * The games play as before: EXPECTED_RESULT, with the final state's digest, did not change.
         *
         * 2026-11-11, the three maps below. The games against the easy bot play as before (their results here did not
         * change): only their messages did, the list of bots sent with the room's state before the game (botChoices) has
         * one more model, "guiado-previo". The game against the normal bot plays otherwise (15 turns, not 11): its check
         * of utilities (hUseful, Usefulness) no longer takes the order of the events (fieldSeq) for a change of the
         * table, asks that the bot loses no material by the play, and judges slow effects and answers in a chain too.
         *
         * 2026-11-22, the three maps below for three games: a look-ahead bot's budgetMs now covers its whole decision (the
         * searches before the trials spend from it too), so with the clock in readings it tries fewer moves and plays otherwise.
         */
        /** LocalMatch.result() at the end of each game: taken on the JVM; JavaScript must give the same. */
        val EXPECTED_RESULT = mapOf(
            "st1-st1-1-easy" to "{\"status\":\"POST_GAME\",\"gamesEnded\":1,\"winnerId\":\"bot\",\"endReason\":\"lives\",\"turns\":13,\"digest\":\"5b0933b455313aaf\"}",
            "st2-st3-2-easy" to "{\"status\":\"POST_GAME\",\"gamesEnded\":1,\"winnerId\":\"local-player\",\"endReason\":\"lives\",\"turns\":17,\"digest\":\"7cfb9cdca9eb552a\"}",
            "st4-st1-3-easy" to "{\"status\":\"POST_GAME\",\"gamesEnded\":1,\"winnerId\":\"bot\",\"endReason\":\"lives\",\"turns\":16,\"digest\":\"3b3f98778597cf30\"}",
            "st3-st4-5-normal" to "{\"status\":\"POST_GAME\",\"gamesEnded\":1,\"winnerId\":\"local-player\",\"endReason\":\"lives\",\"turns\":14,\"digest\":\"ae50163d99ccc0f0\"}",
        )

        /**
         * Every message, the updates sent as the chain resolves included (LINK_STEP, LINK_RESOLVED; taken on the JVM, JavaScript
         * must give the same). Without them the messages give [EXPECTED], as before those updates were sent.
         */
        val EXPECTED_WITH_LINKS = mapOf(
            "st1-st1-1-easy" to "07d397c62b5b08dc",
            "st2-st3-2-easy" to "299a295b0986eb2a",
            // 2026-11-30: only the card texts changed («Una vez por turno: …» in 15 end-of-turn cards; approved by the owner)
            "st4-st1-3-easy" to "88fa15c675cc841e",
            // 2026-11-30: only the card texts changed («Una vez por turno: …» in 15 end-of-turn cards; approved by the owner)
            "st3-st4-5-normal" to "0c16ef8967e485a9",
        )

        /** Taken on the JVM; JavaScript must give the same. */
        val EXPECTED = mapOf(
            "st1-st1-1-easy" to "b57ec25747a3a033",
            "st2-st3-2-easy" to "1ca55ec8c03fb2a5",
            // 2026-11-30: only the card texts changed («Una vez por turno: …» in 15 end-of-turn cards; approved by the owner)
            "st4-st1-3-easy" to "f9e80e87eb86fa94",
            "st3-st4-5-normal" to "21d09f16946c6bde",
        )
    }
}
