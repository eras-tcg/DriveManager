package com.drive.drive_manager.simulator.engine

import kotlin.jvm.JvmStatic
import kotlin.jvm.JvmRecord
import kotlin.math.max
import kotlin.math.min
import com.drive.drive_manager.simulator.room.CardSlot
import com.drive.drive_manager.simulator.room.GameRoom
import com.drive.drive_manager.simulator.room.PlayerState

/**
 * Reactivo–Modificadores of a cost ("Reacciones, modificadores y Reemplazos"): applied right before the event they change
 * (a special summon, playing a card), they lower its cost and keep the event as it is. Some ask for a payment of their own
 * ("puedes agotar esta carta…", "puedes enviar 5 de tus tributos [dragón]…"). Cards declare them in [CardEffects].
 */
object CostModifiers {

    /** A payment's count meaning "tantas como quieras". */
    const val ANY_NUMBER = 99

    /** The event whose cost it changes; EFFECT_SUMMON: "cuando algún aliado fuera a ser invocado por efecto". */
    enum class Event { SPECIAL_SUMMON, PLAY, SUMMON, EFFECT_SUMMON }

    /**
     * Whose it is: the special summon's summoner ("cuando esta carta fuera a invocar…"), any of the player's cards on the
     * field ("cuando fueras a invocar…", a structure) or the card being played itself ("cuando fueras a jugar esta carta").
     */
    enum class Holder { SUMMONER, FIELD, SELF,
        /** "En Tributos: cuando fueras a invocar…": a card of the player's Tributos. */
        TRIBUTES }

    enum class PaymentKind { NONE, TAP_SELF, TRIBUTES_TO_DECK_BOTTOM, TRIBUTE_AS_RESOURCE, TAP_CARD, SELF_DAMAGE,
        /** "puedes colocar N de tus tributos al tope de tu mazo": the player picks which, and orders nothing (the first picked ends up highest). */
        TRIBUTES_TO_DECK_TOP,
        /** "reduce el coste especial en X tributando X recursos del invocador": up to [Payment.count] Recursos of the summoner go to the Tributos. */
        SUMMONER_RESOURCES_TO_TRIBUTES }

    /**
     * What the modifier asks for, if anything.
     *
     * @param withHolder "puedes enviar esta carta y otros 4 tributos [filtro]": the holder (in the Tributos) is one of the cards paid
     * @param per        "puedes enviar hasta 15 de tus tributos Verdes al fondo de tu mazo: por cada 5 reduce en 1 el coste": up to [count]
     *                   cards, and the reduction is applied once per `per` cards sent; null: exactly [count], once
     */
    @JvmRecord
    data class Payment(val kind: PaymentKind?, val count: Int, val filter: CardFilter?, val withHolder: Boolean = false, val per: Int? = null) {

        /** How many times the reduction applies when `paid` cards were given. */
        fun times(paid: Int): Int {
            return if (per != null && per > 0) paid / per else if (paid > 0) 1 else 0
        }

        /** The damage of a [PaymentKind.SELF_DAMAGE] payment. */
        fun damage(): Int {
            return if (filter == null || filter.maxStrength == null) 0 else filter.maxStrength
        }

        /** The player has to choose the cards (the others are applied on their own). */
        fun needsChoice(): Boolean {
            return kind == PaymentKind.TRIBUTES_TO_DECK_BOTTOM || kind == PaymentKind.TRIBUTE_AS_RESOURCE || kind == PaymentKind.TAP_CARD
                    || kind == PaymentKind.SELF_DAMAGE || kind == PaymentKind.TRIBUTES_TO_DECK_TOP || kind == PaymentKind.SUMMONER_RESOURCES_TO_TRIBUTES
        }

        companion object {
            @JvmStatic
            fun none(): Payment {
                return Payment(PaymentKind.NONE, 0, null)
            }

            /** "puedes agotar esta carta": the holder, active. */
            @JvmStatic
            fun tapSelf(): Payment {
                return Payment(PaymentKind.TAP_SELF, 0, null)
            }

            /** "puedes enviar N de tus tributos [filtro] al fondo de tu mazo": the player picks which. */
            @JvmStatic
            fun tributesToDeckBottom(count: Int, filter: CardFilter?): Payment {
                return Payment(PaymentKind.TRIBUTES_TO_DECK_BOTTOM, count, filter)
            }

            /** "puedes añadir 1 de tus tributos [filtro] como recurso de esta carta": the summoner, before the summon. */
            @JvmStatic
            fun tributeAsResource(filter: CardFilter?): Payment {
                return Payment(PaymentKind.TRIBUTE_AS_RESOURCE, 1, filter)
            }

            /** "puedes agotar 1 carta [filtro] bajo tu control": the player picks which (active, on the field). */
            @JvmStatic
            fun tapCard(filter: CardFilter?): Payment {
                return Payment(PaymentKind.TAP_CARD, 1, filter)
            }

            /**
             * "hasta N veces: puedes infligirte X de daño para reducir en 1 el coste especial" (Biok): direct damage by effect to oneself, as many
             * times as the player picks (up to `count`); `filter` unused, the damage is in [Payment.damage].
             */
            @JvmStatic
            fun selfDamage(times: Int, damage: Int): Payment {
                return Payment(PaymentKind.SELF_DAMAGE, times, CardFilter.any().withMaxStrength(damage))
            }
        }
    }

    /**
     * @param label     how it is printed ("Turno Aliado", "Todos Los Turnos"), for the choice
     * @param kinds     the special summon methods it applies to ("evolution"…); empty: all of them
     * @param allyTurn  only on its controller's turn
     * @param condition the rest of its condition ("si tienes 5 o más tributos [dragón]"), on its holder
     * @param reduce    how much it lowers the cost
     * @param card      the card whose cost it lowers ("1 criatura Azul nivel 3 o mayor"); null: any
     * @param amount    a reduction read from the game, added to `reduce` ("en 1 por cada [brujería] en tu descarte"); null: none
     * @param summoner  "Si es nivel 5: reduce el coste especial en 2": only when the special summon's summoner is that; null: any
     * @param gems      "cuando esta carta fuera a invocar especialmente: puedes colocar 3 de tus tributos al tope de tu mazo: gana 1 gema": the
     *                  payment gains these gems (a Reacción–Acción before the summon) instead of lowering the cost; 0: none
     */
    @JvmRecord
    data class CostModifier(
        val label: String?, val event: Event?, val kinds: Set<String>?, val holder: Holder?, val allyTurn: Boolean,
        val condition: Condition?, val payment: Payment?, val reduce: Int, val limit: EffectScript.Limit?, val card: CardFilter?, val amount: Amount?,
        val summoner: CardFilter? = null, val gems: Int = 0,
    ) : Reaction {
        constructor(
            label: String?, event: Event?, kinds: Set<String>?, holder: Holder?, allyTurn: Boolean, condition: Condition?, payment: Payment?,
            reduce: Int,
        ) : this(label, event, kinds, holder, allyTurn, condition, payment, reduce, EffectScript.Limit.NONE)

        constructor(
            label: String?, event: Event?, kinds: Set<String>?, holder: Holder?, allyTurn: Boolean, condition: Condition?, payment: Payment?,
            reduce: Int, limit: EffectScript.Limit?,
        ) : this(label, event, kinds, holder, allyTurn, condition, payment, reduce, limit, null, null)

        /** How much it lowers the cost now. */
        fun reduceNow(room: GameRoom, controller: String?): Int {
            return reduce + (amount?.of(room, controller) ?: 0)
        }
    }

    /** The mark of a limited modifier used this turn (between copies: by the card's name). */
    @JvmStatic
    fun usageKey(player: PlayerState, use: Use): String {
        // A Definitive one counts as the player's Definitive effect of the turn (only 1 per turn, whichever card)
        if (use.modifier.limit == EffectScript.Limit.DEFINITIVE) return player.userId + "|" + EffectEngine.DEFINITIVE_USED
        return player.userId + "|cost-modifier|" + use.holder.cardName!!.trim { it <= ' ' }.lowercase()
    }

    /** A limited modifier was used: it is not offered again this turn. */
    @JvmStatic
    fun markUsed(room: GameRoom, player: PlayerState, use: Use) {
        EffectScript.Limit.take(use.modifier.limit, room.usedThisTurn, usageKey(player, use))
    }

    /** A modifier that applies now, with the card that has it. */
    @JvmRecord
    data class Use(val modifier: CostModifier, val holder: CardSlot)

    private val BY_NAME: MutableMap<String, MutableList<CostModifier>> = HashMap()

    init {
        // The cards register their modifiers when CardEffects loads: load it before the first lookup
        CardEffects.load()
    }

    @JvmStatic
    fun register(cardName: String, vararg modifiers: CostModifier) {
        BY_NAME.getOrPut(cardName.trim { it <= ' ' }.lowercase()) { ArrayList() }.addAll(frozenListOf(*modifiers))
    }

    /** The card's modifiers, by its name in lower case. */
    @JvmStatic
    fun of(name: String?): List<CostModifier> {
        return BY_NAME.valueOr(name, frozenListOf())
    }

    /** The names of the cards with modifiers. */
    @JvmStatic
    fun names(): Set<String> {
        return BY_NAME.keys
    }

    private fun of(card: CardSlot?): List<CostModifier> {
        if (card == null || card.cardName == null) return frozenListOf()
        return BY_NAME.valueOr(CardEffects.nameOf(card.cardName), frozenListOf())
    }

    /**
     * The modifiers that apply now to that event: their holder is where it has to be (active, to exhaust it), it is its
     * controller's turn when they say so, their condition holds and their payment can be made. With no summoner chosen
     * yet, any card of the field could be it (to tell whether the summon is affordable at all).
     */
    @JvmStatic
    fun applicable(room: GameRoom, player: PlayerState?, event: Event?, kind: String?, card: CardSlot?, summoner: CardSlot?): List<Use> {
        if (player == null) return frozenListOf()
        val uses: MutableList<Use> = ArrayList()
        val holders: MutableList<CardSlot> = ArrayList()
        // The card itself ("cuando fueras a jugar / invocar esta carta"), while it is not on the field yet
        if (card != null && !player.field.contains(card)) holders.add(card)
        holders.addAll(player.field)
        holders.addAll(player.tributeZone.filter { c -> c !== card && of(c).any { m -> m.holder == Holder.TRIBUTES } })
        for (holder in holders) {
            // A card face down on the field has no effects (the one being played is not on the field yet)
            if (holder !== card && holder.faceDown) continue
            for (m in of(holder)) {
                if (!appliesTo(m, event) || (!m.kinds!!.isEmpty() && !m.kinds.contains(kind))) continue
                if (m.card != null && (card == null || !m.card.matches(card))) continue
                val onField = player.field.contains(holder)
                val placed = when (m.holder!!) {
                    Holder.SELF -> holder === card
                    Holder.SUMMONER -> if (summoner == null) holder !== card && onField else holder === summoner
                    Holder.FIELD -> holder !== card && onField
                    Holder.TRIBUTES -> holder !== card && player.tributeZone.contains(holder)
                }
                if (!placed) continue
                if (m.allyTurn && player.userId != room.currentTurnUserId) continue
                if (m.condition != null && !m.condition.test(room, null, holder, player.userId)) continue
                // "Si es nivel 5": the summoner chosen, or (none chosen yet) any creature of the field that could be it
                if (m.summoner != null && !(if (summoner != null) m.summoner.matches(summoner)
                        else player.field.any { c -> c !== card && "creature" == c.cardType && m.summoner.matches(c) })) continue
                if (!payable(player, m.payment!!, holder, card, summoner)) continue
                // "puedes agotar…" the player said no to, for this summon
                if (m.payment.kind == PaymentKind.TAP_SELF && card != null && room.usedThisTurn.contains(tapKey(holder, card, false))) continue
                val use = Use(m, holder)
                if (m.limit == EffectScript.Limit.DEFINITIVE && room.firstTurn) continue
                if (EffectScript.Limit.spent(m.limit, room.usedThisTurn, usageKey(player, use))) continue
                uses.add(use)
            }
        }
        return uses
    }

    /**
     * The modifier changes the cost of this event. An absolute change of the card's own summon cost ("si no controlas cartas,
     * esta carta cuesta 1 gema": holder SELF, nothing to pay) is part of its cost, so it also counts when an effect summons it
     * paying its cost, after that effect's own reduction (cost 2, "cuesta 1" with nothing on the field, summoned "reduciendo su
     * coste en 1": it costs 0). One with a payment to choose (Hydra Diente de León) is asked by the effect that summons it.
     */
    private fun appliesTo(m: CostModifier, event: Event?): Boolean {
        if (m.event == event) return true
        // "cuando fueras a invocar esta carta: …" modifies its summon, normal or by effect (designer ruling 2026-12-13, Hydra Diente de León)
        return event == Event.EFFECT_SUMMON && m.event == Event.SUMMON && m.holder == Holder.SELF
    }

    /** `card`: the card whose cost it lowers, never part of the payment ("envía otras 5…": it may be in the Tributos). */
    private fun payable(player: PlayerState, payment: Payment, holder: CardSlot, card: CardSlot?, summoner: CardSlot?): Boolean {
        return when (payment.kind!!) {
            PaymentKind.NONE -> true
            PaymentKind.TAP_SELF -> !holder.tapped
            // The summoner not chosen yet: any of the field could pay it
            PaymentKind.SUMMONER_RESOURCES_TO_TRIBUTES -> if (summoner != null) summoner.resources.orEmpty().size >= (payment.per ?: payment.count)
                else player.field.any { c -> c !== card && c.resources.orEmpty().size >= (payment.per ?: payment.count) }
            PaymentKind.TRIBUTES_TO_DECK_BOTTOM, PaymentKind.TRIBUTE_AS_RESOURCE, PaymentKind.TRIBUTES_TO_DECK_TOP -> tributesFor(player, payment, card).size >= (payment.per ?: payment.count)
                    && (!payment.withHolder || tributesFor(player, payment, card).contains(holder))
            PaymentKind.TAP_CARD -> player.field.count { c -> !c.tapped && payment.filter!!.matches(c) } >= (payment.per ?: payment.count)
            PaymentKind.SELF_DAMAGE -> !player.lifeStack.isEmpty()
        }
    }

    /** How much the cost could go down now, all of them used (to tell whether it is affordable). */
    @JvmStatic
    fun available(room: GameRoom, player: PlayerState?, event: Event?, kind: String?, card: CardSlot?, summoner: CardSlot?): Int {
        return applicable(room, player, event, kind, card, summoner).sumOf { u ->
            val payment = u.modifier.payment!!
            // "tributando X recursos del invocador": as many times as the summoner (or the best one of the field) could pay
            if (payment.kind == PaymentKind.SUMMONER_RESOURCES_TO_TRIBUTES) {
                val most = if (summoner != null) summoner.resources.orEmpty().size
                    else player!!.field.filter { it !== card }.maxOfOrNull { it.resources.orEmpty().size } ?: 0
                u.modifier.reduceNow(room, player!!.userId) * payment.times(min(payment.count, most))
            // "por cada una / por cada 5": as many times as what can pay it
            } else if (payment.per != null && payment.needsChoice()) {
                reductionFor(room, player!!, u, min(payment.count, paymentOptions(player, u, card, summoner).size))
            } else u.modifier.reduceNow(room, player!!.userId)
        }
    }

    /** The player's answer to "puedes agotar esta carta para reducir…" for this summon (Bosque Frondoso), until it is used. */
    @JvmStatic
    fun tapKey(holder: CardSlot, card: CardSlot, yes: Boolean): String {
        return (if (yes) "cost-tap|" else "cost-tap-no|") + holder.instanceId + "|" + card.instanceId
    }

    /**
     * "puedes agotar esta carta para reducir el coste especial en 1" is optional: the first one not answered yet for this card, to
     * ask before the summon (null when there is none, or the cost is already 0).
     */
    @JvmStatic
    fun unansweredTap(room: GameRoom, player: PlayerState?, event: Event?, kind: String?, card: CardSlot?): Use? {
        return unansweredTap(room, player, event, kind, card, null)
    }

    /** `cost`: the cost before the modifiers, so that "Opcionales en Auto" stops asking once it is 0 (null: asked anyway). */
    @JvmStatic
    fun unansweredTap(room: GameRoom, player: PlayerState?, event: Event?, kind: String?, card: CardSlot?, cost: Int?): Use? {
        if (cost != null && autoStops(room, player, event, kind, card, null, cost)) return null
        // Designer ruling 2026-10-31: a cost can be reduced when it is already 0 (it stays 0), so it is asked anyway
        return applicable(room, player, event, kind, card, null).firstOrNull { u ->
            u.modifier.payment!!.kind == PaymentKind.TAP_SELF
                    && !room.usedThisTurn.contains(tapKey(u.holder, card!!, true))
                    && !room.usedThisTurn.contains(tapKey(u.holder, card, false))
        }
    }

    /**
     * Applies those that need no choice while the cost is above 0: a free one (Duregón's) and an exhaustion the player accepted
     * ("puedes agotar"; one not asked, as in a summon by effect, is used when it lowers the cost). Returns the reduction.
     */
    @JvmStatic
    fun applyAutomatic(room: GameRoom, player: PlayerState?, event: Event?, kind: String?, card: CardSlot?, summoner: CardSlot?, cost: Int): Int {
        return applyAutomatic(room, player, event, kind, card, summoner, cost, true)
    }

    /** `taps`: whether "puedes agotar esta carta…" ones may be used (a normal summon uses them only when it could not be paid otherwise). */
    @JvmStatic
    fun applyAutomatic(room: GameRoom, player: PlayerState?, event: Event?, kind: String?, card: CardSlot?, summoner: CardSlot?, cost: Int,
                       taps: Boolean): Int {
        var reduced = 0
        for (use in applicable(room, player, event, kind, card, summoner)) {
            player!!
            if (use.modifier.payment!!.needsChoice()) continue
            if (!taps && use.modifier.payment.kind == PaymentKind.TAP_SELF) continue
            // An exhaustion the player accepted is done even when the cost is already 0; the others only while they lower it
            val accepted = use.modifier.payment.kind == PaymentKind.TAP_SELF && card != null
                    && room.usedThisTurn.contains(tapKey(use.holder, card, true))
            if (cost - reduced <= 0 && !accepted) continue
            if (use.modifier.payment.kind == PaymentKind.TAP_SELF) {
                room.usedThisTurn.remove(tapKey(use.holder, card!!, true))
                use.holder.tapped = true
                EffectEngine.record(room, GameEvent.TAP, player.userId, use.holder, null, null, null, EffectEngine.byEffectOf(use.holder),
                    player.username + " agota " + use.holder.cardName + " para reducir en " + use.modifier.reduceNow(room, player.userId) + " el coste")
            }
            reduced += use.modifier.reduceNow(room, player.userId)
            markUsed(room, player, use)
        }
        // The answers given for this summon are used up
        if (card != null) room.usedThisTurn.removeAll { k -> k.startsWith("cost-tap") && k.endsWith("|" + card.instanceId) }
        // A cost does not go below 0
        return min(reduced, max(0, cost))
    }

    /**
     * "Opcionales en Auto" (the player's choice): the cost reducers stop being asked once the cost, with the reductions already
     * decided (the free ones and the exhaustions accepted), is 0. With On, they are asked even then (designer ruling 2026-10-31).
     */
    @JvmStatic
    fun autoStops(room: GameRoom, player: PlayerState?, event: Event?, kind: String?, card: CardSlot?, summoner: CardSlot?, cost: Int): Boolean {
        if (player == null || card == null || !player.autoOptional || player.skipOptional) return false
        val decided = applicable(room, player, event, kind, card, summoner).filter { u ->
            val k = u.modifier.payment!!.kind
            k == PaymentKind.NONE || (k == PaymentKind.TAP_SELF && room.usedThisTurn.contains(tapKey(u.holder, card, true)))
        }.sumOf { u -> u.modifier.reduceNow(room, player.userId) }
        return cost - decided <= 0
    }

    /** The reduction of a payment the player gave `paid` cards for. */
    @JvmStatic
    fun reductionFor(room: GameRoom, player: PlayerState, use: Use, paid: Int): Int {
        return use.modifier.reduceNow(room, player.userId) * use.modifier.payment!!.times(paid)
    }

    /** What a payment took and how much it lowers the cost. */
    @JvmRecord
    data class Paid(val cards: List<CardSlot>, val reduce: Int)

    /**
     * Pays `use` with the cards the player picked (ids among [paymentOptions]; for SELF_DAMAGE, the lives taken), before `card`'s
     * summon: every kind of payment in one place, for a normal, a special or a by-effect summon. The reduction it gives is
     * [CostModifier.reduceNow] once per [Payment.times] of what was paid (per life for SELF_DAMAGE). It does not mark the use.
     *
     * @param summoner the special summon's summoner, whose Recursos may pay (SUMMONER_RESOURCES_TO_TRIBUTES) or receive
     *                 (TRIBUTE_AS_RESOURCE) it; null: `card` itself
     * @param what     how the cost is named in the history ("el coste especial", "el coste de X")
     */
    @JvmStatic
    fun pay(room: GameRoom, player: PlayerState, use: Use, picks: List<String?>, card: CardSlot, summoner: CardSlot?, what: String): Paid {
        val payment = use.modifier.payment!!
        if (payment.kind == PaymentKind.SELF_DAMAGE) {
            var times = 0
            while (times < min(picks.size, payment.count) && !player.lifeStack.isEmpty()) {
                Answers.selfDamage(room, player, use.holder, payment.damage())
                times++
            }
            return Paid(frozenListOf(), use.modifier.reduceNow(room, player.userId) * times)
        }
        val options = paymentOptions(player, use, card, summoner)
        val paid: MutableList<CardSlot> = ArrayList()
        for (id in picks) {
            val c = options.firstOrNull { it.instanceId == id } ?: continue
            if (paid.contains(c) || paid.size >= payment.count) continue
            when (payment.kind!!) {
                // "puedes agotar 1 carta [filtro] bajo tu control para reducir…": by the modifier's card
                PaymentKind.TAP_CARD -> {
                    if (c.tapped) continue
                    c.tapped = true
                    EffectEngine.record(room, GameEvent.TAP, player.userId, c, null, null, null, EffectEngine.byEffectOf(use.holder),
                        player.username + " agota " + EffectEngine.name(c) + " para reducir " + what)
                }
                // A Recurso of the summoner goes to the Tributos (tributed)
                PaymentKind.SUMMONER_RESOURCES_TO_TRIBUTES -> {
                    val from = summoner ?: card
                    from.resources!!.remove(c)
                    c.faceDown = false
                    player.tributeZone.add(c)
                    EffectEngine.record(room, GameEvent.TRIBUTE, player.userId, c, "resources", "tributeZone", null,
                        frozenMapOf<String, Any?>("byCard", card.instanceId),
                        player.username + " tributa " + EffectEngine.name(c) + " de los recursos de " + EffectEngine.name(from))
                }
                PaymentKind.TRIBUTES_TO_DECK_TOP -> {
                    player.tributeZone.remove(c)
                    c.faceDown = true
                    player.deck.add(0, c)
                    EffectEngine.record(room, GameEvent.SEND, player.userId, c, "tributeZone", "deck", null, frozenMapOf<String, Any?>("position", "top"), null)
                }
                // It becomes a Recurso of the summoner, which passes its Recursos on to the creature it summons
                PaymentKind.TRIBUTE_AS_RESOURCE -> {
                    val to = summoner ?: card
                    player.tributeZone.remove(c)
                    c.faceDown = false
                    to.resources!!.add(c)
                    EffectEngine.record(room, GameEvent.SEND, player.userId, c, "tributeZone", "resources", null, frozenMapOf<String, Any?>("to", to.instanceId),
                        player.username + " añade " + EffectEngine.name(c) + " como recurso de " + EffectEngine.name(to))
                }
                PaymentKind.TRIBUTES_TO_DECK_BOTTOM -> {
                    player.tributeZone.remove(c)
                    c.faceDown = true
                    player.deck.add(c)
                    EffectEngine.record(room, GameEvent.SEND, player.userId, c, "tributeZone", "deck", null, frozenMapOf<String, Any?>("position", "bottom"), null)
                }
                PaymentKind.NONE, PaymentKind.TAP_SELF, PaymentKind.SELF_DAMAGE -> continue
            }
            paid.add(c)
        }
        return Paid(paid, reductionFor(room, player, use, paid.size))
    }

    /** The first one that asks the player for its payment (Flambreik's tributes), or null. */
    @JvmStatic
    fun choice(room: GameRoom, player: PlayerState?, event: Event?, kind: String?, card: CardSlot?, summoner: CardSlot?): Use? {
        return applicable(room, player, event, kind, card, summoner).firstOrNull { u -> u.modifier.payment!!.needsChoice() }
    }

    private fun tributesFor(player: PlayerState, payment: Payment, card: CardSlot?): List<CardSlot> {
        return player.tributeZone.filter { c -> c !== card && payment.filter!!.matches(c) }
    }

    /** The cards that can pay it (`card`: the one whose cost it lowers, left out). */
    @JvmStatic
    fun paymentOptions(player: PlayerState, use: Use, card: CardSlot?): List<CardSlot> = paymentOptions(player, use, card, null)

    /** `summoner`: the special summon's summoner, whose Recursos may pay it. */
    @JvmStatic
    fun paymentOptions(player: PlayerState, use: Use, card: CardSlot?, summoner: CardSlot?): List<CardSlot> {
        val payment = use.modifier.payment!!
        if (payment.kind == PaymentKind.SUMMONER_RESOURCES_TO_TRIBUTES) return summoner?.resources.orEmpty()
        if (payment.kind == PaymentKind.TAP_CARD) return player.field.filter { c -> !c.tapped && payment.filter!!.matches(c) }
        // Each life of the top it may take, one per time
        if (payment.kind == PaymentKind.SELF_DAMAGE) return player.lifeStack.subList(0, min(payment.count, player.lifeStack.size))
        return if (payment.needsChoice()) tributesFor(player, payment, card) else frozenListOf()
    }

    /** The cards the payment's choice shows: the zone its options come from (agotar: the field; the summoner's Recursos; else the Tributos). */
    @JvmStatic
    fun paymentShown(player: PlayerState, use: Use, summoner: CardSlot?): List<CardSlot> = when (use.modifier.payment!!.kind) {
        PaymentKind.TAP_CARD -> player.field
        PaymentKind.SUMMONER_RESOURCES_TO_TRIBUTES -> summoner?.resources.orEmpty()
        else -> player.tributeZone
    }

    /** What is asked, for the choice. */
    @JvmStatic
    fun describe(use: Use): String {
        val payment = use.modifier.payment!!
        if (payment.kind == PaymentKind.TRIBUTE_AS_RESOURCE) {
            return "Puedes añadir 1 de tus tributos " + payment.filter!!.describe() + " como recurso de " + use.holder.cardName +
                    " antes de la invocación. Elige 1, o ninguna."
        }
        if (payment.kind == PaymentKind.SELF_DAMAGE) {
            return "Hasta " + payment.count + " veces: puedes infligirte " + payment.damage() + " de daño directo para reducir en " + use.modifier.reduce +
                    " el coste especial. Elige tantas vidas del tope como veces, o ninguna."
        }
        if (payment.kind == PaymentKind.TAP_CARD && payment.per != null) {
            val many = if (payment.count >= ANY_NUMBER) "tantas cartas bajo tu control como quieras" else "hasta " + payment.count + " cartas bajo tu control"
            return "Puedes agotar " + many + " (cada una " + payment.filter!!.describe() + "): por cada " +
                    (if (payment.per == 1) "una" else payment.per.toString()) + " reduce en " + use.modifier.reduce + " el coste. Elige las cartas, o ninguna."
        }
        if (payment.kind == PaymentKind.TAP_CARD) {
            return "Puedes agotar 1 carta " + payment.filter!!.describe() + " bajo tu control para reducir en " + use.modifier.reduce +
                    " el coste especial. Elige 1, o ninguna."
        }
        if (payment.kind == PaymentKind.SUMMONER_RESOURCES_TO_TRIBUTES) {
            return "Puedes tributar hasta " + payment.count + " recursos del invocador: por cada " + (payment.per ?: 1) + " reduce en " +
                    use.modifier.reduce + " el coste especial. Elige los recursos, o ninguno."
        }
        if (payment.kind == PaymentKind.TRIBUTES_TO_DECK_TOP) {
            return "Puedes colocar " + payment.count + " de tus tributos " + payment.filter!!.describe() + " al tope de tu mazo" +
                    (if (use.modifier.gems > 0) " para ganar " + use.modifier.gems + (if (use.modifier.gems == 1) " gema" else " gemas")
                    else " para reducir en " + use.modifier.reduce + " el coste") + ". Elige " + payment.count + ", o ninguna."
        }
        if (payment.kind == PaymentKind.TRIBUTES_TO_DECK_BOTTOM && payment.per != null) {
            return "Puedes enviar hasta " + payment.count + " de tus tributos " + payment.filter!!.describe() + " al fondo de tu mazo: por cada " + payment.per +
                    " reduce en " + use.modifier.reduce + " el coste. Elige las cartas, o ninguna."
        }
        val what = if (payment.kind == PaymentKind.TRIBUTES_TO_DECK_BOTTOM && payment.withHolder)
            "enviar " + use.holder.cardName + " y otros " + (payment.count - 1) + " tributos " + payment.filter!!.describe() + " al fondo de tu mazo"
        else if (payment.kind == PaymentKind.TRIBUTES_TO_DECK_BOTTOM)
            "enviar " + payment.count + " de tus tributos " + payment.filter!!.describe() + " al fondo de tu mazo" else "pagarlo"
        return "Puedes " + what + " para reducir en " + use.modifier.reduce + " el coste. Elige " + payment.count +
                ", o ninguna para pagar el coste completo."
    }
}
