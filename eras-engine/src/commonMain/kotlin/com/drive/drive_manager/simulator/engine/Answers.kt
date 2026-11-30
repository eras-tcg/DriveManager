package com.drive.drive_manager.simulator.engine

import com.drive.drive_manager.simulator.platform.Platform
import kotlin.jvm.JvmStatic
import com.drive.drive_manager.simulator.engine.Chain.activate
import com.drive.drive_manager.simulator.engine.Chain.advance
import com.drive.drive_manager.simulator.engine.Chain.paying
import com.drive.drive_manager.simulator.engine.Chain.picked
import com.drive.drive_manager.simulator.engine.Chain.rank
import com.drive.drive_manager.simulator.engine.Chain.responses
import com.drive.drive_manager.simulator.engine.CombatRules.startCombat
import com.drive.drive_manager.simulator.engine.EffectEngine.SUMMON_SACRIFICE
import com.drive.drive_manager.simulator.engine.EffectEngine.canPay
import com.drive.drive_manager.simulator.engine.EffectEngine.find
import com.drive.drive_manager.simulator.engine.EffectEngine.findAnywhere
import com.drive.drive_manager.simulator.engine.EffectEngine.frontLine
import com.drive.drive_manager.simulator.engine.EffectEngine.ids
import com.drive.drive_manager.simulator.engine.EffectEngine.inFrontLine
import com.drive.drive_manager.simulator.engine.EffectEngine.locate
import com.drive.drive_manager.simulator.engine.EffectEngine.log
import com.drive.drive_manager.simulator.engine.EffectEngine.lookingAs
import com.drive.drive_manager.simulator.engine.EffectEngine.loseByLives
import com.drive.drive_manager.simulator.engine.EffectEngine.name
import com.drive.drive_manager.simulator.engine.EffectEngine.names
import com.drive.drive_manager.simulator.engine.EffectEngine.pay
import com.drive.drive_manager.simulator.engine.EffectEngine.plural
import com.drive.drive_manager.simulator.engine.EffectEngine.record
import com.drive.drive_manager.simulator.engine.EffectEngine.script
import com.drive.drive_manager.simulator.engine.Removals.answerRemoval
import com.drive.drive_manager.simulator.engine.Resolution.looker
import com.drive.drive_manager.simulator.engine.Rituals.addsUpTo
import com.drive.drive_manager.simulator.engine.Rituals.handRitual
import com.drive.drive_manager.simulator.engine.Rituals.requirement
import com.drive.drive_manager.simulator.engine.Rituals.ritualByPlayer
import com.drive.drive_manager.simulator.engine.Rituals.ritualCost
import com.drive.drive_manager.simulator.engine.SpecialRequirements.NO_SUMMONER
import com.drive.drive_manager.simulator.engine.SpecialRequirements.checkMaterials
import com.drive.drive_manager.simulator.engine.SpecialRequirements.fieldPiecesDiscount
import com.drive.drive_manager.simulator.engine.SpecialRequirements.findDeclared
import com.drive.drive_manager.simulator.engine.SpecialRequirements.specialRequirement
import com.drive.drive_manager.simulator.engine.SpecialRequirements.specialSource
import com.drive.drive_manager.simulator.engine.SpecialSummons.DISCOUNT_MATERIALS
import com.drive.drive_manager.simulator.engine.SpecialSummons.answerSummonInsteadOfRemoval
import com.drive.drive_manager.simulator.engine.SpecialSummons.handSpecial
import com.drive.drive_manager.simulator.engine.SpecialSummons.specialByPlayer
import com.drive.drive_manager.simulator.engine.SpecialSummons.specialSummon
import com.drive.drive_manager.simulator.engine.Summons.NORMAL_SUMMON
import com.drive.drive_manager.simulator.engine.Summons.completeAscension
import com.drive.drive_manager.simulator.engine.Summons.normalSummon
import com.drive.drive_manager.simulator.engine.Summons.play
import com.drive.drive_manager.simulator.engine.Summons.playFromLives
import com.drive.drive_manager.simulator.engine.Summons.regulatoryDraw
import com.drive.drive_manager.simulator.room.CardSlot
import com.drive.drive_manager.simulator.room.GameRoom
import com.drive.drive_manager.simulator.room.PlayerState

/**
 * The players' answers to the engine's choices: the rules' own (Ritual, move up, Reforzar, chaining, responding) here; an
 * effect step's choice is applied by [Steps].
 */
object Answers {

    // ------------------------------------------------------------------ Answers

    /**
     * The player's answer to the pending prompt.
     *
     * @param chosen chosen card instance ids
     * @param order  for prompts with `reorderRest`: the cards that were not chosen, in the order they go to the deck bottom
     * @return an error message, or null when accepted
     */
    @JvmStatic
    fun answer(room: GameRoom, userId: String?, promptId: String?, chosen: List<String>?, order: List<String>?): String? {
        val prompt = room.prompt
        if (prompt == null || prompt.id != promptId) return "No hay ninguna elección pendiente"
        if (prompt.playerId != userId) return "Esta elección le corresponde al otro jugador"
        val picks: List<String> = chosen ?: frozenListOf()
        if (HashSet(picks).size != picks.size) return "Elegiste la misma carta dos veces"
        // A special summon or a Ritual is always given up with nothing chosen ("No invocar"), whatever its materials need
        val givenUp = picks.isEmpty() && (PromptPurpose.SPECIAL.`is`(prompt.purpose) || PromptPurpose.RITUAL.`is`(prompt.purpose))
        if (!givenUp && (picks.size < prompt.min || picks.size > prompt.max)) {
            return if (prompt.min == prompt.max)
                "Debes elegir " + prompt.min + " " + plural(prompt.min, "carta", "cartas")
            else "Puedes elegir hasta " + prompt.max + " " + plural(prompt.max, "carta", "cartas")
        }
        val allowed: MutableSet<String?> = HashSet(prompt.validIds)
        if (prompt.effects != null) prompt.effects!!.forEach { e -> allowed.add(e.effectId) }
        if (!allowed.containsAll(picks)) return "Esa carta no cumple lo que pide el efecto"
        val player = room.getPlayer(userId) ?: return "No estás en la partida"

        // Creatures that move up to the Línea frontal, all at once
        if (PromptPurpose.ADVANCE.`is`(prompt.purpose)) {
            room.prompt = null
            val moved: MutableList<String> = ArrayList()
            for (id in picks) {
                val card = find(player.field, id)
                if (card == null || inFrontLine(card)) continue
                card.y = 25.0
                moved.add(name(card))
                record(room, GameEvent.MOVE, userId, card, null, "frontLine", null, frozenMapOf<String, Any?>("reason", "advance"), null)
            }
            if (!moved.isEmpty()) log(room, player.username + " sube a la línea frontal: " + moved.joinToString(", "), room.eventSeq)
            advance(room)
            return null
        }

        // Enlace: the position of a creature that entered the Línea frontal, and its formation
        if (PromptPurpose.FORMATION_ENTRY.`is`(prompt.purpose)) {
            room.prompt = null
            Formations.answerEntry(room, player, prompt, picks)
            advance(room)
            return null
        }

        val other = answerRules(room, prompt, player, picks)
        if (other != null) return if (other.isEmpty()) null else other

        // Combat choices: the blocker, or the enemy forced to block by Provocar
        if (PromptPurpose.BLOCK_SWAP.`is`(prompt.purpose) || PromptPurpose.DAMAGE_REPLACE.`is`(prompt.purpose)) {
            room.prompt = null
            if (PromptPurpose.BLOCK_SWAP.`is`(prompt.purpose)) CombatRules.swapBlocker(room, player, prompt, picks)
            else CombatRules.replaceDamage(room, player, picks)
            advance(room)
            return null
        }
        if (prompt.purpose != null) {
            val c = room.combat
            room.prompt = null
            if (c != null && !picks.isEmpty()) {
                val defender = room.getPlayer(c.defenderId)!!
                val blocker = find(defender.field, picks[0])
                if (blocker != null) {
                    blocker.tapped = true
                    c.blockerId = blocker.instanceId
                    val forced = PromptPurpose.PROVOKE.`is`(prompt.purpose)
                    record(room, GameEvent.BLOCK, defender.userId, blocker, null, null, null, frozenMapOf<String, Any?>("forced", forced),
                        name(blocker) + (if (forced) " debe bloquear (Provocar)" else " bloquea el ataque"))
                    // "cuando un aliado sea declarado bloqueador: en su lugar, puedes …" (Comandante Veterano)
                    if (CombatRules.offerBlockerSwap(room, defender, blocker)) return null
                }
            }
            advance(room)
            return null
        }

        // An optional triggered effect: activate it or let it go
        val queue = room.triggerQueue
        if (!queue.isEmpty() && queue[0].id == prompt.effectId) {
            val effect = queue.removeAt(0)
            room.prompt = null
            if (!picks.isEmpty()) {
                activate(room, effect)
            } else {
                record(room, GameEvent.EFFECT_DECLINED, userId, null, null, null, effect, null,
                    player.username + " no activa el efecto " + effect.label + " de " + effect.sourceName)
            }
            advance(room)
            return null
        }

        val effect = room.chain.firstOrNull { e -> e.id == prompt.effectId } ?: return "El efecto ya no está pendiente"
        val paying = paying(effect)
        val step = if (paying) script(effect).cost!![effect.costIndex] else script(effect).steps!![effect.stepIndex]
        val repeat = booleanArrayOf(false)
        // Cleared first: the step may ask something else right away (a special summon's move up)
        room.prompt = null
        val error = Resolution.apply(room, effect, step, player, picks, order, repeat)
        if (error != null) {
            room.prompt = prompt
            return error
        }
        if (!repeat[0]) {
            if (paying) effect.costIndex = effect.costIndex + 1
            else effect.stepIndex = effect.stepIndex + 1
        }
        advance(room)
        return null
    }

    /**
     * Answers to choices made by the rules rather than by an effect step: Ritual from the hand, moving up after a
     * special summon, Reforzar, playing a life, the order of simultaneous triggers and responding to a chain.
     *
     * @return null if the prompt is not one of these, "" when done, or an error
     */
    /** Direct damage of `damage` to oneself by an effect (Biok's payment): the top life, as direct damage does. */
    @JvmStatic
    fun selfDamage(room: GameRoom, player: PlayerState, by: CardSlot, damage: Int) {
        EffectEngine.loseTopLife(room, player, damage, player.userId, null, by.instanceId,
            player.username + " se inflige " + damage + " de daño (" + name(by) + "): ")
        if (player.lifeStack.isEmpty()) loseByLives(room, player)
    }

    /** The choices of a replacement of a removal ("en su lugar"), answered by [answerRemoval]. */
    private val REMOVAL_REPLACEMENTS = listOf(PromptPurpose.REPLACE, PromptPurpose.REPLACE_HAND, PromptPurpose.REPLACE_MATERIALS,
        PromptPurpose.REPLACE_GUARD, PromptPurpose.REPLACE_RESOURCES, PromptPurpose.REPLACE_LIFE, PromptPurpose.REPLACE_TAP,
        PromptPurpose.REPLACE_DISCARD, PromptPurpose.REPLACE_SACRIFICE, PromptPurpose.REPLACE_DESTROY)

    @JvmStatic
    fun answerRules(room: GameRoom, prompt: Prompt, player: PlayerState, picks: List<String>): String? {
        val looker = if (prompt.subjectId == null) null else findAnywhere(room, player.userId, prompt.subjectId)
        // A Ritual's choice reads the table as the creature being summoned does ("coste o nivel")
        if (PromptPurpose.RITUAL.`is`(prompt.purpose)) return EffectEngine.summoningAs(looker) { answerRulesAs(room, prompt, player, picks) }
        return lookingAs(looker) { answerRulesAs(room, prompt, player, picks) }
    }

    @JvmStatic
    fun answerRulesAs(room: GameRoom, prompt: Prompt, player: PlayerState, picks: List<String>): String? {
        val userId = player.userId
        val purpose = prompt.purpose
        if (PromptPurpose.REPLACE_SUMMON.`is`(purpose)) {
            val error = answerSummonInsteadOfRemoval(room, prompt, player, picks)
            return error ?: ""
        }
        if (PromptPurpose.DAMAGE_TRIBUTE.`is`(purpose)) {
            val error = CombatRules.answerDamageTribute(room, prompt, player, picks)
            return error ?: ""
        }
        if (PromptPurpose.SUMMON_SACRIFICE.`is`(purpose)) {
            val card = find(player.hand, prompt.subjectId)
            room.prompt = null
            if (card == null) {
                advance(room)
                return ""
            }
            room.usedThisTurn.add(SUMMON_SACRIFICE + card.instanceId + "|" + (if (picks.isEmpty()) "-" else picks.joinToString(",")))
            val y = if (prompt.summonerId == null) "" else prompt.summonerId!!
            val error = normalSummon(room, userId, card.instanceId, 50.0, if (y.isEmpty()) null else y.toDouble())
            if (error != null) {
                room.usedThisTurn.removeAll { k -> k.startsWith(SUMMON_SACRIFICE + card.instanceId + "|") }
                room.prompt = prompt
                return error
            }
            return ""
        }
        if (REMOVAL_REPLACEMENTS.any { it.`is`(purpose) }) {
            val error = answerRemoval(room, prompt, player, picks)
            if (error != null) return error
            advance(room)
            return ""
        }
        if (PromptPurpose.RITUAL.`is`(purpose)) {
            if (picks.isEmpty()) {
                room.prompt = null
                advance(room)
                return ""
            }
            val card = find(player.hand, prompt.subjectId)
            if (card == null) {
                room.prompt = null
                return "Esa carta ya no está en tu mano"
            }
            if (prompt.summonerId == null) {
                // This answer is the summoner: the Ritual goes on as if the card had been dropped onto it
                room.prompt = null
                val error = ritualByPlayer(room, userId, card.instanceId, picks[0])
                if (error != null) {
                    room.prompt = prompt
                    return error
                }
                return ""
            }
            val used: MutableList<CardSlot?> = ArrayList()
            // An enemy can be used too ("puedes utilizar un enemigo considerándolo [tipo]": RitualParts)
            val opponent = room.getPlayer(room.getOpponentId(userId))
            for (id in picks) used.add(find(player.field, id) ?: if (opponent == null) null else find(opponent.field, id))
            val summoner = if (prompt.summonerId != null) find(player.field, prompt.summonerId) else used[0]
            if (summoner == null || used.contains(null)) return "Esa criatura ya no está en el campo"
            val others: MutableList<CardSlot> = ArrayList()
            for (u in used) others.add(u!!)
            others.remove(summoner)
            val req = requirement(card)
            val all: MutableList<CardSlot> = ArrayList(others)
            all.add(summoner)
            if (req!!.parts.isNotEmpty()) RitualParts.check(room, player, card, req.parts, summoner, others)?.let { return it }
            else if (!req.sum && others.size < req.extra) return "Elige al menos " + req.extra + (if (req.extra == 1) " aliado más" else " aliados más")
            if (req.sum && !req.allAddUp(all)) {
                val total = all.sumOf { it.getLevel()!! }
                return "Los niveles suman " + total + ": deben sumar exactamente " + req.sumText()
            }
            if (!canPay(room, userId, ritualCost(room, userId, card))) return "Ya no tienes gemas suficientes"
            room.prompt = null
            handRitual(room, player, card, summoner, others)
            return ""
        }
        if (PromptPurpose.COST_TAP.`is`(purpose)) {
            val card = specialSource(player, prompt.subjectId)
            val holder = if (prompt.validIds.isEmpty()) null else find(player.field, prompt.validIds[0])
            room.prompt = null
            if (card == null || holder == null) {
                advance(room)
                return ""
            }
            room.usedThisTurn.add(CostModifiers.tapKey(holder, card, !picks.isEmpty()))
            val normal = if (prompt.summonerId != null && prompt.summonerId!!.startsWith(NORMAL_SUMMON))
                prompt.summonerId!!.substring(NORMAL_SUMMON.length) else null
            val error = if (normal != null) normalSummon(room, userId, card.instanceId, 50.0, if (normal.isEmpty()) null else normal.toDouble())
            else specialByPlayer(room, userId, card.instanceId, prompt.summonerId)
            if (error != null) {
                // Without it the summon cannot be paid: ask again
                room.usedThisTurn.remove(CostModifiers.tapKey(holder, card, !picks.isEmpty()))
                room.prompt = prompt
                return if (picks.isEmpty()) "Sin esa reducción no puedes pagar el coste especial" else error
            }
            return ""
        }
        if (PromptPurpose.SPECIAL.`is`(purpose)) {
            val card = specialSource(player, prompt.subjectId)
            if (picks.isEmpty() || card == null) {
                room.prompt = null
                advance(room)
                return if (card == null) "Esa carta ya no está en tu mano" else ""
            }
            if (prompt.summonerId == null) {
                room.prompt = null
                val error = specialByPlayer(room, userId, card.instanceId, picks[0])
                if (error != null) {
                    room.prompt = prompt
                    return error
                }
                return ""
            }
            val req = specialRequirement(card)
            val materials: MutableList<CardSlot> = ArrayList()
            if (req!!.declaredSummoner()) {
                // The summoner declared from the hand or the Tributos is its first material; it enters the Retaguardia
                val declared = findDeclared(player, req, prompt.summonerId) ?: return "Esa criatura ya no está disponible"
                materials.add(declared)
            }
            val noSummoner = req.declaredSummoner() || NO_SUMMONER == prompt.summonerId
            val summoner = if (noSummoner) null else find(player.field, prompt.summonerId)
            for (id in picks) {
                var material = find(player.tributeZone, id)
                if (material == null) material = find(player.field, id)
                if (material == null) material = find(player.hand, id)
                // "materiales … en descarte" (Velkerop-1)
                if (material == null && req.materialZones!!.contains("discardPile")) material = find(player.discardPile, id)
                if (material == null) return "Esa criatura ya no está disponible"
                materials.add(material)
            }
            if (summoner == null && !noSummoner) return "Esa criatura ya no está disponible"
            val expected = req.materialCount + (if (req.declaredSummoner()) 1 else 0)
            if (noSummoner && (if (req.moreMaterials) materials.size < expected else materials.size != expected))
                return "Elige " + req.materialCount + (if (req.moreMaterials) " o más" else "") + " criaturas"
            val wrong = if (noSummoner) null else checkMaterials(req, summoner, materials)
            if (wrong != null) return wrong
            if (!canPay(room, userId, card.specialCost!! - fieldPiecesDiscount(player, card, summoner, materials) -
                        CostModifiers.available(room, player, CostModifiers.Event.SPECIAL_SUMMON, "materialization", card, summoner)))
                return "Ya no tienes gemas suficientes"
            room.prompt = null
            handSpecial(room, player, card, req, summoner, materials, if (find(player.hand, card.instanceId) != null) "hand" else "tributeZone")
            return ""
        }
        if (PromptPurpose.ASSAULT.`is`(purpose)) {
            room.prompt = null
            val card = find(player.field, prompt.subjectId)
            if (card != null && !picks.isEmpty() && !inFrontLine(card)) {
                card.y = 25.0
                card.tapped = true
                record(room, GameEvent.MOVE, userId, card, null, "frontLine", null, frozenMapOf<String, Any?>("reason", "Asalto"),
                    name(card) + " entra agotada en la línea frontal (Asalto)")
            }
            advance(room)
            return ""
        }
        if (PromptPurpose.ASCEND_GAIN.`is`(purpose)) {
            // Mandatory: whatever the answer, the Ascenso goes on (the gain applies as it happens)
            room.prompt = null
            val card = specialSource(player, prompt.subjectId)
            val summoner = find(player.field, prompt.summonerId)
            if (card != null && summoner != null) {
                handSpecial(room, player, card, specialRequirement(card)!!, summoner, frozenListOf(),
                        if (find(player.hand, card.instanceId) != null) "hand" else "tributeZone")
            }
            advance(room)
            return ""
        }
        if (PromptPurpose.ASCEND_ATTACK.`is`(purpose)) {
            room.prompt = null
            val card = specialSource(player, prompt.subjectId)
            val summoner = find(player.field, prompt.summonerId)
            if (card == null || summoner == null) {
                advance(room)
                return ""
            }
            val fromZone = if (find(player.hand, card.instanceId) != null) "hand" else "tributeZone"
            if (picks.isEmpty()) {
                // No attack: the Ascenso goes on as asked (its cost modifiers are asked there)
                room.pendingAscension = PendingAscension(userId, card.instanceId, summoner.instanceId, fromZone)
                completeAscension(room)
                advance(room)
                return ""
            }
            val target = if (picks[0] == summoner.instanceId) null else picks[0]
            room.pendingAscension = PendingAscension(userId, card.instanceId, summoner.instanceId, fromZone)
            startCombat(room, userId, summoner, target, true, null)
            advance(room)
            return ""
        }
        if (PromptPurpose.SUMMONER_DISCOUNT.`is`(purpose) && prompt.summonerId != null && prompt.summonerId!!.startsWith(NORMAL_SUMMON)) {
            // A normal summon's payment (Summons.SUMMON_DISCOUNT): the summon goes on with it
            val card = find(player.hand, prompt.subjectId)
            room.prompt = null
            if (card == null) {
                advance(room)
                return ""
            }
            val key = Summons.SUMMON_DISCOUNT + card.instanceId + "|" + picks.joinToString(",")
            room.usedThisTurn.add(key)
            val y = prompt.summonerId!!.substring(NORMAL_SUMMON.length)
            val error = normalSummon(room, userId, card.instanceId, 50.0, if (y.isEmpty()) null else y.toDouble())
            if (error != null) {
                room.usedThisTurn.remove(key)
                room.prompt = prompt
                return error
            }
            return ""
        }
        if (PromptPurpose.SUMMONER_DISCOUNT.`is`(purpose)) {
            val card = specialSource(player, prompt.subjectId)
            val summoner = find(player.field, prompt.summonerId)
            if (card == null || summoner == null) {
                room.prompt = null
                advance(room)
                return ""
            }
            val req = specialRequirement(card)
            val use = CostModifiers.choice(room, player, CostModifiers.Event.SPECIAL_SUMMON, req!!.kind, card, summoner)
            val count = if (use == null) 0 else use.modifier.payment!!.count
            val selfDamage = use != null && use.modifier.payment!!.kind == CostModifiers.PaymentKind.SELF_DAMAGE
            // "tributando X recursos del invocador": up to the count, the reduction once per card (or per `per` cards)
            val fromSummoner = use != null && use.modifier.payment!!.kind == CostModifiers.PaymentKind.SUMMONER_RESOURCES_TO_TRIBUTES
            if (!picks.isEmpty() && (if (selfDamage || fromSummoner) picks.size > count else picks.size != count)) return "Elige $count cartas, o ninguna"
            if (!picks.isEmpty() && use != null && use.modifier.payment!!.withHolder && !picks.contains(use.holder.instanceId))
                return "Debes incluir " + name(use.holder)
            val reduce = if (picks.isEmpty() || use == null) 0 else use.modifier.reduceNow(room, userId) *
                    (if (selfDamage) picks.size else if (fromSummoner) use.modifier.payment!!.times(picks.size) else 1)
            // Without it, the others still apply on their own
            if (!canPay(room, userId, card.specialCost!! - reduce -
                        CostModifiers.available(room, player, CostModifiers.Event.SPECIAL_SUMMON, req.kind, card, summoner) +
                        (if (use == null) 0 else if (fromSummoner) use.modifier.reduceNow(room, userId) *
                                use.modifier.payment!!.times(kotlin.math.min(count, summoner.resources.orEmpty().size))
                        else use.modifier.reduceNow(room, userId))))
                return "Sin la reducción no tienes gemas suficientes: elige $count cartas"
            // The materials chosen before this payment (Biok)
            val kept = room.usedThisTurn.firstOrNull { k -> k.startsWith(DISCOUNT_MATERIALS + card.instanceId + "|") }
            val keptMaterials: MutableList<CardSlot> = ArrayList()
            if (kept != null) {
                room.usedThisTurn.remove(kept)
                val list = kept.substring((DISCOUNT_MATERIALS + card.instanceId + "|").length)
                // As Java's String.split: the empty strings at the end are left out
                for (id in if (list.isEmpty()) arrayOf<String>() else JavaText.split(Platform.regex(","), list)) {
                    val at = locate(player, id)
                    if (at != null) keptMaterials.add(at.card!!)
                }
            }
            if (!picks.isEmpty() && use != null) CostModifiers.markUsed(room, player, use)
            room.prompt = null
            val paid: MutableList<CardSlot> = ArrayList()
            val asResource = use != null && use.modifier.payment!!.kind == CostModifiers.PaymentKind.TRIBUTE_AS_RESOURCE
            if (selfDamage) {
                var i = 0
                while (i < picks.size && !player.lifeStack.isEmpty()) {
                    Answers.selfDamage(room, player, use!!.holder, use.modifier.payment!!.damage())
                    i++
                }
            }
            for (id in if (selfDamage) frozenListOf<String>() else picks) {
                // "puedes agotar 1 carta [filtro] bajo tu control para reducir…"
                if (use != null && use.modifier.payment!!.kind == CostModifiers.PaymentKind.TAP_CARD) {
                    val t = find(player.field, id)
                    if (t == null || t.tapped) continue
                    t.tapped = true
                    record(room, GameEvent.TAP, userId, t, null, null, null, null, player.username + " agota " + name(t) + " para reducir el coste especial")
                    continue
                }
                if (fromSummoner) {
                    // A Recurso of the summoner goes to the Tributos (tributed)
                    val r = find(summoner.resources, id) ?: continue
                    summoner.resources!!.remove(r)
                    r.faceDown = false
                    player.tributeZone.add(r)
                    paid.add(r)
                    record(room, GameEvent.TRIBUTE, userId, r, "resources", "tributeZone", null, frozenMapOf<String, Any?>("byCard", card.instanceId),
                        player.username + " tributa " + name(r) + " de los recursos de " + name(summoner))
                    continue
                }
                val c = find(player.tributeZone, id) ?: continue
                player.tributeZone.remove(c)
                paid.add(c)
                if (use != null && use.modifier.payment!!.kind == CostModifiers.PaymentKind.TRIBUTES_TO_DECK_TOP) {
                    c.faceDown = true
                    player.deck.add(0, c)
                    record(room, GameEvent.SEND, userId, c, "tributeZone", "deck", null, frozenMapOf<String, Any?>("position", "top"), null)
                    continue
                }
                if (asResource) {
                    // It becomes a Recurso of the summoner, which passes its Recursos on to the creature it summons
                    c.faceDown = false
                    summoner.resources!!.add(c)
                    record(room, GameEvent.SEND, userId, c, "tributeZone", "resources", null, frozenMapOf<String, Any?>("to", summoner.instanceId),
                        player.username + " añade " + name(c) + " como recurso de " + name(summoner))
                    continue
                }
                c.faceDown = true
                player.deck.add(c)
                record(room, GameEvent.SEND, userId, c, "tributeZone", "deck", null, frozenMapOf<String, Any?>("position", "bottom"), null)
            }
            val sentToTop = use != null && use.modifier.payment!!.kind == CostModifiers.PaymentKind.TRIBUTES_TO_DECK_TOP
            if (reduce > 0 && fromSummoner) log(room, name(use!!.holder) + " reduce en " + reduce + " el coste especial", room.eventSeq)
            else if (reduce > 0) log(room, player.username + (if (sentToTop) " coloca " + paid.size + " tributos al tope de su mazo: " else " envía " + paid.size +
                    " tributos al fondo de su mazo: ") + name(use!!.holder) + " reduce en " + reduce + " el coste especial" + names(paid), room.eventSeq)
            // "…: gana 1 gema" (a Reacción–Acción before the summon)
            if (!paid.isEmpty() && use != null && use.modifier.gems > 0) {
                room.sharedCounter = EffectEngine.clamp(room.sharedCounter + use.modifier.gems * EffectEngine.direction(room, userId))
                record(room, GameEvent.GAIN_GEMS, userId, use.holder, null, null, null, frozenMapOf<String, Any?>("count", use.modifier.gems),
                    player.username + " coloca " + paid.size + " tributos al tope de su mazo y gana " + EffectEngine.gemsText(use.modifier.gems)
                            + " (" + name(use.holder) + ")")
            }
            specialSummon(room, player, card, req, summoner, keptMaterials, if (find(player.hand, card.instanceId) != null) "hand" else "tributeZone",
                reduce, null)
            advance(room)
            return ""
        }
        if (PromptPurpose.SPECIAL_FRONT.`is`(purpose)) {
            room.prompt = null
            val card = find(player.field, prompt.subjectId)
            if (!picks.isEmpty() && card != null && !inFrontLine(card)) {
                card.y = 25.0
                record(room, GameEvent.MOVE, userId, card, null, "frontLine", null, frozenMapOf<String, Any?>("reason", "special-summon"),
                    name(card) + " sube a la línea frontal tras su invocación especial")
            }
            val effect = if (prompt.effectId == null) null else room.chain.firstOrNull { e -> e.id == prompt.effectId }
            regulatoryDraw(room, player, effect)
            advance(room)
            return ""
        }
        if (PromptPurpose.REINFORCE.`is`(purpose)) {
            room.prompt = null
            val card = find(player.hand, prompt.subjectId)
            if (!picks.isEmpty() && card != null) {
                player.hand.remove(card)
                card.faceDown = false
                player.lifeStack.add(card)
                record(room, GameEvent.SEND, userId, card, "hand", "lifeStack", null, frozenMapOf<String, Any?>("reinforce", true),
                    player.username + " refuerza con " + name(card) + ": va bocarriba al fondo de su pila de vidas")
            }
            // The last life not reinforced: the player loses at once, before anything its loss triggers (rule 2.1)
            if (player.lifeStack.isEmpty()) loseByLives(room, player)
            advance(room)
            return ""
        }
        // A utility or structure lost as a life, revealed on top of the lives: played from there, else it goes to the hand
        if (PromptPurpose.LIFE_PLAY.`is`(purpose)) {
            room.prompt = null
            val card = find(player.lifeStack, prompt.subjectId)
            if (card != null) {
                val lifeCost = CardEffects.lifePlayCost(card)
                if (!picks.isEmpty() && canPay(room, userId, lifeCost)) {
                    pay(room, userId, lifeCost)
                    playFromLives(room, player, card, lifeCost)
                } else {
                    player.lifeStack.remove(card)
                    player.hand.add(card)
                    record(room, GameEvent.SEND, userId, card, "lifeStack", "hand", null, null,
                        name(card) + " va a la mano de " + player.username)
                }
            }
            if (player.lifeStack.isEmpty()) loseByLives(room, player)
            advance(room)
            return ""
        }
        if (PromptPurpose.ORDER.`is`(purpose)) {
            room.prompt = null
            // The group at the head of the queue, chained in the order the sources were picked
            val queue = room.triggerQueue
            val head = rank(queue[0], room.currentTurnUserId)
            val group: MutableList<PendingEffect> = ArrayList()
            while (!queue.isEmpty() && rank(queue[0], room.currentTurnUserId) == head) group.add(queue.removeAt(0))
            // The chosen one is chained now; the rest are asked for again
            group.sortWith(comparingInt<PendingEffect> { e ->
                var position = picks.size
                for (at in picks.indices) if (picked(e, picks[at])) {
                    position = at
                    break
                }
                position
            })
            group[0].ordered = true
            queue.addAll(0, group)
            advance(room)
            return ""
        }
        if (PromptPurpose.END_PHASE_CHOICE.`is`(purpose)) {
            room.prompt = null
            when {
                picks.isEmpty() -> room.usedThisTurn.add(TurnRules.END_PHASE_PASSED + userId)
                picks[0] == TurnRules.REGULAR_EFFECTS -> room.usedThisTurn.add(TurnRules.END_PHASE_REGULARS)
                else -> {
                    val chosen = room.triggerQueue.firstOrNull { e -> e.delayed && e.id == picks[0] }
                        ?: room.triggerQueue.firstOrNull { e -> e.delayed && picked(e, picks[0]) }
                    if (chosen != null) TurnRules.apply(room, chosen)
                }
            }
            advance(room)
            return ""
        }
        if (PromptPurpose.OPTIONAL.`is`(purpose)) {
            room.prompt = null
            val queue = room.triggerQueue
            val group = Chain.headGroup(room)
            if (picks.isEmpty()) {
                // No more: the rest of this player's optional effects are not activated
                for (e in group) {
                    queue.remove(e)
                    record(room, GameEvent.EFFECT_DECLINED, userId, null, null, null, e, null,
                        player.username + " no activa el efecto " + e.label + " de " + e.sourceName)
                }
            } else {
                // The chosen one goes first and is chained now (activateNext pays its cost next)
                val chosen = group.firstOrNull { e -> e.id == picks[0] } ?: group.firstOrNull { e -> picked(e, picks[0]) }
                if (chosen != null) {
                    queue.remove(chosen)
                    chosen.confirmed = true
                    queue.add(0, chosen)
                }
            }
            advance(room)
            return ""
        }
        if (PromptPurpose.PRIORITY.`is`(purpose)) {
            val top = if (room.chain.isEmpty()) null else room.chain[room.chain.size - 1]
            if (top == null) {
                room.prompt = null
                return ""
            }
            if (picks.isEmpty()) {
                top.passed.add(userId)
            } else {
                val response = responses(room, userId, top).firstOrNull { e -> e.sourceInstanceId == picks[0] } ?: return "Ese efecto ya no puede activarse"
                response.id = room.nextId("eff")
                activate(room, response)
            }
            room.prompt = null
            advance(room)
            return ""
        }
        return null
    }
}
