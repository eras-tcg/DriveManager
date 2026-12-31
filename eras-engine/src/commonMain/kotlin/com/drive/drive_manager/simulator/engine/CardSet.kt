package com.drive.drive_manager.simulator.engine

import com.drive.drive_manager.simulator.platform.AtomicCounter
import com.drive.drive_manager.simulator.platform.LocalValue
import com.drive.drive_manager.simulator.room.GameRoom
import kotlin.concurrent.Volatile
import kotlin.jvm.JvmField
import kotlin.jvm.JvmStatic

/**
 * The programmed cards of one version, by name: what [CardEffects], [CostModifiers] and [GrantedEffects] look up. A process may
 * hold several at once (cards published while games are being played): each room plays with its own ([CardsInUse]).
 *
 * @throws IllegalStateException when a card is there twice
 */
class CardSet(definitions: List<CardDefinition>) {

    /** Tells the sets of a process apart (what is remembered of one does not count for another). */
    @JvmField
    val serial: Long = SERIALS.incrementAndGet()

    internal val nameByKey: MutableMap<String, String> = HashMap()
    internal val byName: MutableMap<String, List<EffectScript>> = HashMap()
    /** Inherited effects ("heredables"): what a card gives the creature it is a Recurso of (rule 11.4.0.3). */
    internal val inherited: MutableMap<String, List<EffectScript>> = HashMap()
    internal val continuous: MutableMap<String, List<CardEffects.Continuous>> = HashMap()
    internal val inheritedContinuous: MutableMap<String, List<CardEffects.Continuous>> = HashMap()
    /** Enlace: the link effects, what a card gives the members of its formation it points to (Formations). */
    internal val formation: MutableMap<String, FormationEffects> = HashMap()
    internal val replacements: MutableMap<String, List<CardEffects.Replacement>> = HashMap()
    /** Replacements a card gives as a Recurso (inherited). */
    internal val inheritedReplacements: MutableMap<String, List<CardEffects.Replacement>> = HashMap()
    /** What cards change in the rules themselves: [CardTraits]. */
    internal val traits: MutableMap<String, CardTraits> = HashMap()
    /** Special summon Requerimientos programmed by hand: [RequirementSpec]. */
    internal val requirements: MutableMap<String, RequirementSpec> = HashMap()
    /** What cards do before an event, other than cost changes and replacements of a removal: [Reaction]. */
    internal val reactions: MutableMap<String, List<Reaction>> = HashMap()
    internal val costModifiers: MutableMap<String, MutableList<CostModifiers.CostModifier>> = HashMap()
    /** The effects the cards grant, by their marker ([GrantedEffects.marker]). */
    internal val granted: MutableMap<String, EffectScript> = HashMap()

    init {
        definitions.forEach(::add)
    }

    /** What the files say of a card, to the registries. */
    private fun add(d: CardDefinition) {
        val name = d.name!!
        val other = nameByKey.put(CardKeys.key(name), name)
        check(other == null || other == name) { "La misma carta en dos archivos: \"$other\" y \"$name\"" }
        if (!d.effects().isEmpty()) byName[name] = d.effects()
        if (!d.inherited().isEmpty()) inherited[name] = d.inherited()
        grant(d.effects())
        grant(d.inherited())
        if (!d.continuous().isEmpty()) continuous[name] = d.continuous()
        if (!d.inheritedContinuous().isEmpty()) inheritedContinuous[name] = d.inheritedContinuous()
        if (d.traits != null) traits[name] = d.traits
        if (d.requirement != null) requirements[name] = d.requirement
        val others: MutableList<Reaction> = ArrayList()
        val instead: MutableList<CardEffects.Replacement> = ArrayList()
        for (r in d.reactions()) {
            if (r is CostModifiers.CostModifier) modify(name, frozenListOf(r))
            else if (r is CardEffects.Replacement) instead.add(r)
            else others.add(r)
        }
        if (!instead.isEmpty()) replacements[name] = instead
        if (!others.isEmpty()) reactions[name] = others
        val given = d.inheritedReactions().map { it as CardEffects.Replacement }
        if (!given.isEmpty()) inheritedReplacements[name] = given
        if (d.formation != null) {
            formation[name] = d.formation
            grant(d.formation.effects())
        }
    }

    internal fun modify(cardName: String, modifiers: List<CostModifiers.CostModifier>) {
        costModifiers.getOrPut(cardName.trim { it <= ' ' }.lowercase()) { ArrayList() }.addAll(modifiers)
    }

    internal fun grant(scripts: List<EffectScript>) {
        for (script in scripts) {
            for (step in (script.cost ?: frozenListOf()) + (script.steps ?: frozenListOf())) {
                if (step is EffectStep.GrantEffect && step.effect != null) granted[GrantedEffects.marker(step.effect)] = step.effect
            }
        }
    }

    private companion object {
        val SERIALS = AtomicCounter()
    }
}

/** The cards a room plays with. They change only between games ([set]), never in the middle of one. */
class CardsInUse(@JvmField @Volatile var set: CardSet)

/**
 * Which cards the engine looks up: those of the room being played on this thread ([inRoom], [with]), else the latest.
 * A process that never changes its cards (the browser) needs none of this: the latest are its only ones.
 */
object CardSets {

    private val current = LocalValue<CardsInUse?> { null }

    @Volatile
    private var latest: CardSet? = null

    /** The cards new games are played with: those of [CardSources] until others are [taken][take]. */
    @JvmStatic
    fun latest(): CardSet = latest ?: FIRST.value.also { if (latest == null) latest = it }

    /** Not a delegate ("by lazy"): in JS each reading of one makes objects, and this is read at every lookup. */
    private val FIRST: Lazy<CardSet> = lazy { CardSet(CardSources.cards()) }

    /** New games are played with these from now on; the ones in course keep theirs. */
    @JvmStatic
    fun take(cards: CardSet) {
        latest = cards
    }

    /** The cards to look up now, on this thread. */
    @JvmStatic
    fun current(): CardSet = current.get()?.set ?: latest()

    /** Runs `block` with the room's cards; a room without its own is played with the ones there were. */
    @JvmStatic
    fun <T> inRoom(room: GameRoom, block: () -> T): T {
        val cards = room.cards ?: return block()
        return using(cards, block)
    }

    /** Runs `block` with these cards. */
    @JvmStatic
    fun <T> with(cards: CardSet, block: () -> T): T = using(CardsInUse(cards), block)

    private fun <T> using(cards: CardsInUse, block: () -> T): T {
        val before = current.get()
        if (before === cards) return block()
        current.set(cards)
        try {
            return block()
        } finally {
            current.set(before)
        }
    }
}
