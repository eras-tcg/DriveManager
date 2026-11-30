package com.drive.drive_manager.simulator.engine.effects.selection

import kotlin.jvm.JvmStatic
import com.drive.drive_manager.simulator.engine.ClassChanges
import com.drive.drive_manager.simulator.engine.NameChanges
import com.drive.drive_manager.simulator.engine.frozenListOf
import com.drive.drive_manager.simulator.engine.effects.model.Selector
import com.drive.drive_manager.simulator.engine.effects.runtime.EffectContext
import com.drive.drive_manager.simulator.room.CardSlot
import com.drive.drive_manager.simulator.room.PlayerState

/**
 * Resolves a [Selector], with the rules on what an effect may reach in one place: the Retaguardia cannot be reached by
 * the opponent's effects and a creature in the Retaguardia cannot affect enemies (rule 4.0.6.2); a card that cannot be a target
 * can still be picked by an effect that does not say "elige" (rule 11.10).
 */
object Selection {

    /** The cards shown for the choice: what is in the selector's zones within reach, whether or not it can be picked. */
    @JvmStatic
    fun pool(ctx: EffectContext, selector: Selector): List<CardSlot> {
        if (selector.special != null) return ctx.specialShown(selector.special)
        val pool = ArrayList<CardSlot>()
        if (selector.owner != Selector.Owner.OPPONENT) addZones(pool, ctx, ctx.player(), selector.zones, false)
        if (selector.owner != Selector.Owner.YOU && ctx.opponent() != null) addZones(pool, ctx, ctx.opponent(), selector.zones, true)
        return pool
    }

    /** The cards that can be picked now. */
    @JvmStatic
    fun candidates(ctx: EffectContext, selector: Selector, target: Boolean): List<CardSlot> {
        if (selector.special != null) return ctx.specialOptions(selector.special)
        val found = ArrayList<CardSlot>()
        for (card in pool(ctx, selector)) {
            val self = ctx.isSelf(card)
            if (selector.mode() == Selector.Mode.SELF && !self) continue
            if (!selector.filter().matches(card) && !(self && selector.self() == Selector.Self.REQUIRE)) continue
            if (selector.self() == Selector.Self.EXCLUDE && self) continue
            if (selector.relative != null && !relative(ctx, selector.relative, card)) continue
            if (ctx.isOpponents(card) && ctx.onField(card)) {
                // An enemy is a creature (the opponent's lives, tributes… are cards of theirs)
                if (!ctx.isCreature(card)) continue
                if (target && ctx.immune(card)) continue
            }
            found.add(card)
        }
        if (selector.mode() == Selector.Mode.NEWEST) found.reverse()
        return found
    }

    private fun relative(ctx: EffectContext, r: Selector.Relative, card: CardSlot): Boolean {
        if (r.level != null && ctx.amount(r.level) != card.getLevel()) return false
        if (r.maxLevel != null) {
            val level = card.getLevel()
            if (level == null || level > ctx.amount(r.maxLevel)) return false
        }
        if (r.maxStrength != null && ctx.strength(card) > ctx.amount(r.maxStrength)) return false
        if (r.to == null) return true
        val other = ctx.relativeTo(r.to) ?: return false
        if (r.compareLevel != null) {
            val cardLevel = card.getLevel() ?: return false
            val level = ctx.levelOf(other) + r.plus
            val holds = when (r.compareLevel) {
                Selector.Compare.EQUAL -> cardLevel == level
                Selector.Compare.AT_MOST -> cardLevel <= level
                Selector.Compare.LESS -> cardLevel < level
                Selector.Compare.GREATER -> cardLevel > level
            }
            if (!holds) return false
        }
        if (r.compareStrength != null) {
            val mine = ctx.strength(card)
            val theirs = ctx.strength(other)
            // "con fuerza mayor a esta carta", "de fuerza menor a esta carta"
            val holds = when (r.compareStrength) {
                Selector.Compare.EQUAL -> mine == theirs
                Selector.Compare.AT_MOST -> mine <= theirs
                Selector.Compare.LESS -> mine < theirs
                Selector.Compare.GREATER -> mine > theirs
            }
            if (!holds) return false
        }
        // Their names now ("cambia el nombre original de esta carta": NameChanges)
        val name = NameChanges.name(card)
        val otherName = NameChanges.name(other)
        if (r.differentName && name != null && name.equals(otherName, ignoreCase = true)) return false
        if (r.sameName && (name == null || !name.equals(otherName, ignoreCase = true))) return false
        if (r.sharesClass) {
            val theirs: List<String> = ClassChanges.classes(other)
            val classes = ClassChanges.classes(card)
            if (classes.none { t -> theirs.any { t.equals(it, ignoreCase = true) } }) return false
        }
        return true
    }

    /** As Java's `String.split(",")`: the empty strings at the end are left out, unless nothing matched. */
    private fun splitZones(zones: String): List<String> {
        val parts = zones.split(",")
        return if (parts.size == 1) parts else parts.dropLastWhile { it.isEmpty() }
    }

    private fun addZones(into: MutableList<CardSlot>, ctx: EffectContext, whose: PlayerState?, zones: String?, enemy: Boolean) {
        for (raw in splitZones(zones!!)) {
            // As Java's trim(): what is at most a space
            val zone = raw.trim { it <= ' ' }
            // "si elegiste 1 aliado": of what the memory has, only the player's own cards
            if (zone.startsWith("savedOwn:")) {
                if (!enemy) for (id in ctx.saved(zone.substring("savedOwn:".length))) {
                    val card = ctx.find(id)
                    if (card != null && !ctx.isOpponents(card)) into.add(card)
                }
                continue
            }
            // "súbela a tu mano" (the rest of an effect, later): of what the memory has, only what is still on the field
            if (zone.startsWith("savedOnField:")) {
                if (!enemy) for (id in ctx.saved(zone.substring("savedOnField:".length))) {
                    val card = ctx.find(id)
                    if (card != null && ctx.onField(card)) into.add(card)
                }
                continue
            }
            if (zone.startsWith("saved:")) {
                if (!enemy) for (id in ctx.saved(zone.substring("saved:".length))) {
                    val card = ctx.find(id)
                    // Rule 11.10.2: a target that left the enemy's Línea frontal is no longer valid
                    if (card != null && !(ctx.isOpponents(card) && !ctx.inFrontLine(card))) into.add(card)
                }
                continue
            }
            if (zone == "pickableAllies" || zone == "pickableAttackers" || zone == "attackers") {
                if (!enemy) into.addAll(ctx.pickable(zone))
                continue
            }
            if (zone == "clash") {
                val card = ctx.clashing()
                // Taken once: it belongs to the opponent, whichever side is being read
                if (card != null && !into.contains(card)) into.add(card)
                continue
            }
            if (zone == "thisCard") {
                val card = if (enemy) null else ctx.find(ctx.selfId())
                if (card != null && ctx.onField(card)) into.add(card)
                continue
            }
            // "una de las criaturas utilizadas para invocarla especialmente"
            if (zone == "usedToSummon") {
                if (!enemy) into.addAll(ctx.usedToSummon())
                continue
            }
            // "un aliado enlazado a esta carta": the other members of its formation
            if (zone == "formation") {
                if (!enemy) into.addAll(ctx.formationMates())
                continue
            }
            // "dicho aliado" (the one that dealt the direct damage)
            if (zone == "eventAttacker") {
                val card = if (enemy) null else ctx.eventAttacker()
                if (card != null) into.add(card)
                continue
            }
            if (zone == "subjectOrSummoned") {
                val card = if (enemy) null else ctx.subjectOrSummoned()
                if (card != null) into.add(card)
                continue
            }
            if (zone == "subjectOrSelf") {
                val card = if (enemy) null else ctx.subjectOrSelf()
                if (card != null) into.add(card)
                continue
            }
            if (zone == "eventOnField") {
                val card = if (enemy) null else ctx.eventCardOnField()
                if (card != null && !(ctx.isOpponents(card) && !ctx.inFrontLine(card))) into.add(card)
                continue
            }
            if (zone == "event") {
                val card = if (enemy) null else ctx.eventCard()
                if (card != null) into.add(card)
                continue
            }
            // "1 de tus vidas, excepto la del tope"
            if (zone == "livesBelowTop") {
                if (whose != null) into.addAll(whose.lifeStack.drop(1))
                continue
            }
            if (zone == "looked") {
                if (!enemy) into.addAll(ctx.looked())
                continue
            }
            if (zone.startsWith("materials") || zone.startsWith("resources")) {
                if (!enemy) into.addAll(ctx.attached(zone))
                continue
            }
            // "tu aliado de mayor fuerza": your creatures with the highest strength (a tie: any of them)
            if (zone == "strongestAllies") {
                if (!enemy) {
                    val creatures = whose!!.field.filter { ctx.isCreature(it) }
                    val top = creatures.maxOfOrNull { ctx.strength(it) }
                    if (top != null) into.addAll(creatures.filter { ctx.strength(it) == top })
                }
                continue
            }
            val allies = zone == "allies"
            // "Este efecto afecta la Retaguardia enemiga y la Línea frontal": the whole field, the enemy Retaguardia too
            val anyLine = zone == "anyLine"
            val onField = allies || anyLine || zone == "field" || zone == "frontLine" || zone == "backLine"
            if (!onField) {
                into.addAll(ctx.zone(whose, zone))
                continue
            }
            // Rule 4.0.6.2: effects reach only the enemies of the Línea frontal, and only from yours
            // ("afecta la Retaguardia enemiga y la Línea frontal" reaches them from the Retaguardia too: designer, Serafín)
            if (enemy && ctx.inRetaguardia() && !anyLine) continue
            for (card in whose!!.field) {
                val front = ctx.inFrontLine(card)
                if (allies && !ctx.isCreature(card)) continue
                if (zone == "frontLine" && !front) continue
                if (zone == "backLine" && front) continue
                if (enemy && !front && !anyLine) continue
                into.add(card)
            }
        }
    }
}
