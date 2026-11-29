package com.drive.drive_manager.simulator.room

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** The pre-room shows each seat's deck cover (the card its owner chose for it), not their Iniciador. */
class DeckCoverTest {

    private fun card(id: String, starter: Boolean): CardSlot {
        val c = CardSlot()
        c.instanceId = "i-$id"
        c.cardId = id
        c.starter = starter
        return c
    }

    private val shelf = object : DeckChoice.Shelf {
        override fun find(deckId: String): DeckChoice.Found? =
            if (deckId != "d1") null
            else DeckChoice.Found("Mi mazo", false, null, { listOf(card("a", true), card("b", false)) }, "https://img/b.jpg")
        override fun nextInstanceId(): String = "n"
        override fun refresh(room: GameRoom, cardId: String): Boolean = false
    }

    @Test
    fun theSeatTakesTheDeckCoverAndTheRivalSeesItButNotTheDeckList() {
        val room = GameRoom()
        room.roomId = "r"
        room.editor = true
        for (id in listOf("p1", "p2")) room.players[id] = PlayerState(id, id)
        val action = GameAction()
        action.type = "SET_DECK"
        action.payload = mutableMapOf("deckId" to "d1")
        assertNull(DeckChoice.setDeck(room, "p1", action, shelf).error)
        assertEquals("https://img/b.jpg", room.getPlayer("p1")!!.deckImage)

        room.editor = false
        val seen = StateMask.forViewer(GameStateUpdate.from(room, "X", "p1"), "p2", false).players!!["p1"]!!
        assertEquals("https://img/b.jpg", seen.deckImage)
        assertTrue(seen.originalDeck.isEmpty(), "the rival's deck list, its Iniciador included, stays out")
    }
}
