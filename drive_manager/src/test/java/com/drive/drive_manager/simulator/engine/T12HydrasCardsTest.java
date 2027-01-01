package com.drive.drive_manager.simulator.engine;

import com.drive.drive_manager.simulator.room.CardSlot;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;

import java.util.HashMap;
import java.util.List;
import java.util.Map;

import static com.drive.drive_manager.simulator.engine.TestTable.*;
import static org.assertj.core.api.Assertions.assertThat;

/**
 * Cards in testing T12, archetype Hydras (2026-11-19): one test (or more) per programmed effect, from the printed text.
 */
@Tag("cards")
@Tag("t12")
class T12HydrasCardsTest extends CardBatchSupport {

    private static CardSlot hydra(String id, String name, Integer cost, int level, int strength) {
        CardSlot c = withClasses(card(id, name, cost, level, "G"), "hydra", "dragón");
        c.setStrength(strength);
        return c;
    }

    private static CardSlot evolution(CardSlot c, int specialCost) {
        c.setSpecialSummonKind("evolution");
        c.setSpecialCost(specialCost);
        return c;
    }

    private static CardSlot ramphirior(String id) { return evolution(hydra(id, "Ramphirior", 2, 2, 5), 1); }
    private static CardSlot leviadra(String id) { return evolution(hydra(id, "Leviadra", 2, 2, 4), 1); }
    private static CardSlot talassidra(String id) { return evolution(hydra(id, "Talassidra", 3, 3, 7), 2); }
    private static CardSlot chalybris(String id) { return evolution(hydra(id, "Chalybris, las Escamas Fundidas", 7, 5, 13), 4); }

    private static CardSlot enemy(String id, int strength) {
        CardSlot c = card(id, "Enemigo " + id, 1, 1, "R");
        c.setStrength(strength);
        return c;
    }

    private void evolve(CardSlot card, CardSlot summoner) {
        if (!host.getHand().contains(card)) host.getHand().add(card);
        assertThat(SpecialSummons.specialByPlayer(room, "host", card.getInstanceId(), summoner.getInstanceId())).isNull();
        stayBack();
    }

    private void stayBack() {
        Prompt p = room.getPrompt();
        if (p != null && PromptPurpose.SPECIAL_FRONT.is(p.getPurpose())) answer(p);
    }

    private void settle() {
        for (int i = 0; i < 40; i++) {
            Prompt p = room.getPrompt();
            if (p == null) {
                if (room.getCombat() == null) break;
                Chain.advance(room);
                continue;
            }
            if (PromptPurpose.ORDER.is(p.getPurpose())) answer(p, p.getValidIds().get(0));
            else Answers.answer(room, p.getPlayerId(), p.getId(), List.of(), List.of());
        }
    }

    private void yes() {
        answer(room.getPrompt(), room.getPrompt().getValidIds().get(0));
    }

    // ------------------------------------------------------------------ G01 Ramphirior

    @Test
    void ramphiriorTributedAsAResourceIsSummonedAndTakesALevelOneHydraForAGem() {
        CardSlot holder = onField(host, hydra("ho", "Portador", 3, 3, 7), BACK);
        CardSlot ramph = ramphirior("rp");
        holder.getResources().add(ramph);
        CardSlot small = onField(host, hydra("sm", "Hydra Uno", 1, 1, 2), BACK);
        // A Recurso tributed (an effect): it goes to the Tributos from the Recursos
        holder.getResources().remove(ramph);
        host.getTributeZone().add(ramph);
        EffectEngine.record(room, GameEvent.TRIBUTE, "host", ramph, "resources", "tributeZone", null,
                new HashMap<>(Map.of("ownerId", "host")), "tributa");
        Chain.advance(room);
        untilOffered(ramph);
        accept(ramph);
        yes();
        answer("sm");
        settle();
        assertThat(host.getField()).contains(ramph);
        assertThat(ramph.getResources()).containsExactly(small);
        // Ramphirior 2 - 1, + 1
        assertThat(gems()).isEqualTo(8 - 1 + 1);
    }

    @Test
    void ramphiriorAsAResourceDealsFourUnlessTheOpponentExhaustsAnAlly() {
        CardSlot holder = onField(host, hydra("ho", "Portador", 3, 3, 7));
        holder.getResources().add(ramphirior("rp"));
        CardSlot guard = onField(guest, enemy("en", 2));
        guard.setTapped(true);
        assertThat(CombatRules.attackByPlayer(room, "host", "ho", null)).isNull();
        settle();
        // No active ally to exhaust: 4 damage by the effect (one life of strength 3 and 1 more), then the attack's 7
        assertThat(guest.getLifeStack().size()).isLessThan(3);
    }

    @Test
    void ramphiriorAsAResourceIsStoppedWhenTheOpponentExhaustsAnAlly() {
        CardSlot holder = onField(host, hydra("ho", "Portador", 3, 3, 7));
        holder.getResources().add(ramphirior("rp"));
        CardSlot guard = onField(guest, enemy("en", 2));
        assertThat(CombatRules.attackByPlayer(room, "host", "ho", null)).isNull();
        Prompt p = room.getPrompt();
        assertThat(p.getPlayerId()).isEqualTo("guest");
        answer(p, "en");
        assertThat(guard.isTapped()).isTrue();
        assertThat(room.getTimeline().stream().noneMatch(e -> GameEvent.LIFE_DAMAGE.equals(e.getType()) && e.getData() != null
                && e.getData().get("attackerId") == null)).isTrue();
    }

    // ------------------------------------------------------------------ G02 Leviadra

    @Test
    void leviadraMillsThreeAndSendsFiveHydrasToSummonSpecially() {
        for (int i = 0; i < 5; i++) host.getDiscardPile().add(hydra("h" + i, "Hydra " + i, 1, 1, 1));
        CardSlot tala = talassidra("ta");
        host.getHand().add(tala);
        CardSlot summoner = onField(host, hydra("s1", "Uno", 1, 1, 2), BACK);
        CardSlot levi = leviadra("lv");
        evolve(levi, summoner);
        assertThat(host.getTributeZone()).hasSize(3);
        yes();
        answer("h0", "h1", "h2", "h3", "h4");
        answer("ta");
        stayBack();
        settle();
        assertThat(host.getField()).contains(tala);
        assertThat(tala.getResources()).contains(levi);
        // Leviadra 1, Talassidra 2 - 1
        assertThat(gems()).isEqualTo(8 - 1 - 1);
    }

    @Test
    void leviadraAsAResourceDestroysUpToTwoWeakEnemies() {
        CardSlot holder = onField(host, hydra("ho", "Portador", 3, 3, 7));
        holder.getResources().add(leviadra("lv"));
        CardSlot e1 = onField(guest, enemy("e1", 3));
        CardSlot e2 = onField(guest, enemy("e2", 2));
        assertThat(CombatRules.attackByPlayer(room, "host", "ho", null)).isNull();
        untilOffered(holder);
        accept(holder);
        answer("e1", "e2");
        settle();
        assertThat(guest.getDiscardPile()).contains(e1, e2);
    }

    // ------------------------------------------------------------------ G03 Talassidra

    @Test
    void talassidraDestroysTheExhaustedWeakEnemies() {
        CardSlot e1 = onField(guest, enemy("e1", 5));
        e1.setTapped(true);
        CardSlot e2 = onField(guest, enemy("e2", 2));
        CardSlot summoner = onField(host, hydra("s2", "Dos", 2, 2, 4));
        evolve(talassidra("ta"), summoner);
        settle();
        assertThat(guest.getDiscardPile()).containsExactly(e1);
        assertThat(guest.getField()).contains(e2);
        assertThat(host.getTributeZone()).isEmpty();
    }

    @Test
    void talassidraMillsAndTakesAHydraAsAResourceWhenNothingWasDestroyed() {
        host.getDeck().add(2, hydra("hx", "Hydra Mazo", 1, 1, 1));
        CardSlot summoner = onField(host, hydra("s2", "Dos", 2, 2, 4));
        CardSlot tala = talassidra("ta");
        evolve(tala, summoner);
        assertThat(host.getTributeZone()).hasSize(3);
        answer("hx");
        settle();
        assertThat(tala.getResources()).extracting(CardSlot::getInstanceId).contains("hx");
    }

    @Test
    void talassidraAsAResourceReactivatesAHydraExhaustedOnTheOpponentsTurn() {
        CardSlot holder = onField(host, hydra("ho", "Portador", 3, 3, 7));
        holder.getResources().addAll(List.of(talassidra("ta"), card("r1", "R1", 1, 1, "G"), card("r2", "R2", 1, 1, "G")));
        room.setCurrentTurnUserId("guest");
        holder.setTapped(true);
        EffectEngine.record(room, GameEvent.TAP, "guest", holder, null, null, null, null, "agota");
        Chain.advance(room);
        untilOffered(holder);
        accept(holder);
        answer("ta", "r1", "r2");
        settle();
        assertThat(holder.isTapped()).isFalse();
        assertThat(holder.getResources()).isEmpty();
    }

    // ------------------------------------------------------------------ G04 Chalybris

    @Test
    void chalybrisTakesAHydraOrDragonAsAResource() {
        CardSlot dragon = withClasses(card("dr", "Dragón", 1, 1, "G"), "dragón");
        host.getTributeZone().add(dragon);
        CardSlot summoner = onField(host, hydra("s4", "Cuatro", 4, 4, 10), BACK);
        CardSlot ch = chalybris("ch");
        evolve(ch, summoner);
        answer("dr");
        settle();
        assertThat(ch.getResources()).contains(dragon);
    }

    @Test
    void chalybrisEvolvesIntoAHydraOfTheTributosOnAttackAndDestroysTheWeakestActiveEnemy() {
        CardSlot ch = onField(host, chalybris("ch"));
        CardSlot next = evolution(hydra("nx", "Hydra Seis", 9, 6, 16), 5);
        host.getTributeZone().add(next);
        CardEffects.registerRequirement("hydra seis", Req.summoner(5));
        try {
            CardSlot weak = onField(guest, enemy("e1", 2));
            CardSlot strong = onField(guest, enemy("e2", 4));
            assertThat(CombatRules.attackByPlayer(room, "host", "ch", null)).isNull();
            untilOffered(ch);
            accept(ch);
            answer("nx");
            answer(room.getPrompt(), room.getPrompt().getValidIds().contains("ch") ? new String[]{"ch"} : new String[0]);
            settle();
            assertThat(host.getField()).contains(next);
            assertThat(guest.getDiscardPile()).contains(weak);
            assertThat(guest.getField()).contains(strong);
            assertThat(gems()).isEqualTo(8 - 2);
        } finally {
            CardEffects.registerRequirement("hydra seis", null);
        }
    }

    @Test
    void chalybrisAsAResourceTributesItselfAndAHydraToDestroyTheTopLife() {
        CardSlot holder = onField(host, hydra("ho", "Portador", 7, 5, 13));
        holder.getResources().addAll(List.of(chalybris("ch"), hydra("hr", "Hydra Recurso", 1, 1, 1)));
        assertThat(CombatRules.attackByPlayer(room, "host", "ho", null)).isNull();
        untilOffered(holder);
        accept(holder);
        answer("hr");
        settle();
        assertThat(holder.getResources()).isEmpty();
        // The attack's damage took the first life; at the end of the attack the next top one is destroyed
        assertThat(guest.getDiscardPile()).extracting(CardSlot::getInstanceId).contains("gl1");
    }

    // ------------------------------------------------------------------ G05 Tenacidad de Hydra

    @Test
    void tenacidadLetsAnAllySummonAHydraOfAnotherNameForOneLessAndOneMoreAtTheSameLevel() {
        CardSlot summoner = onField(host, hydra("s2", "Dos", 2, 2, 4), BACK);
        CardSlot tala = talassidra("ta");
        CardSlot levi = leviadra("lv");
        host.getTributeZone().addAll(List.of(tala, levi));
        CardSlot tenacidad = utility("tn", "Tenacidad de Hydra", 1, "G");
        tenacidad.setLevel(3);
        play(tenacidad);
        answer("ta");
        answer("s2");
        stayBack();
        settle();
        assertThat(host.getField()).contains(tala);
        // Tenacidad 1, Talassidra 2 - 1 (level 3 vs 2: no more)
        assertThat(gems()).isEqualTo(8 - 1 - 1);
    }

    @Test
    void tenacidadReducesOneMoreWhenTheSummonerHasTheSameLevel() {
        CardSlot summoner = onField(host, hydra("s2", "Dos", 2, 2, 4), BACK);
        CardSlot levi = leviadra("lv");
        levi.setSpecialCost(2);
        host.getTributeZone().add(levi);
        CardSlot tenacidad = utility("tn", "Tenacidad de Hydra", 1, "G");
        play(tenacidad);
        answer("lv");
        answer("s2");
        stayBack();
        settle();
        assertThat(host.getField()).contains(levi);
        // Tenacidad 1, Leviadra 2 - 1 - 1
        assertThat(gems()).isEqualTo(8 - 1);
    }

    // En Mano: "cuando un aliado fuera a ser removido: puedes tributar 2 de sus recursos para jugar esta carta sin pagar su coste"

    private CardSlot tenacidadInHand(String id) {
        CardSlot c = utility(id, "Tenacidad de Hydra", 1, "G");
        c.setLevel(3);
        host.getHand().add(c);
        return c;
    }

    /** An ally of the host with that many Recursos ("<id>r0"…), in the Línea frontal. */
    private CardSlot allyWith(String id, int resources) {
        CardSlot ally = onField(host, hydra(id, "Aliado " + id, 3, 3, 3));
        for (int i = 0; i < resources; i++) ally.getResources().add(card(id + "r" + i, "Recurso " + id + i, 1, 1, "G"));
        return ally;
    }

    private void destroyedByTheOpponent(CardSlot... allies) {
        for (CardSlot ally : allies) Removals.destroy(room, ally, host, false, EffectEngine.CAUSE_EFFECT, "guest", null, null);
        Chain.advance(room);
    }

    private boolean offered(CardSlot tenacidad) {
        Prompt p = room.getPrompt();
        return p != null && PromptPurpose.REPLACE.is(p.getPurpose()) && p.getPlayerId().equals("host")
                && p.getEffects().stream().anyMatch(e -> e.sourceId().equals(tenacidad.getInstanceId()));
    }

    /** The times a card was played, sent or destroyed, in the order of the game's history. */
    private int seqOf(String type, CardSlot card) {
        for (int i = 0; i < room.getTimeline().size(); i++) {
            GameEvent e = room.getTimeline().get(i);
            if (type.equals(e.getType()) && card.getInstanceId().equals(e.getCardInstanceId())) return i;
        }
        return -1;
    }

    @Test
    void tenacidadFromTheHandIsPlayedFreeForTwoRecursosAndTheAllyIsStillRemoved() {
        CardSlot ally = allyWith("a", 2);
        CardSlot summoner = onField(host, hydra("s2", "Dos", 2, 2, 4), BACK);
        CardSlot levi = leviadra("lv");
        levi.setSpecialCost(2);
        host.getTributeZone().add(levi);
        CardSlot tenacidad = tenacidadInHand("tn");
        destroyedByTheOpponent(ally);
        assertThat(offered(tenacidad)).isTrue();
        answer(room.getPrompt(), room.getPrompt().getValidIds().get(0));
        // The Recursos to the Tributos, not to the Descarte with the ally, which is removed before the "En Juego" resolves
        assertThat(host.getTributeZone()).extracting(CardSlot::getInstanceId).contains("ar0", "ar1");
        assertThat(host.getField()).doesNotContain(ally);
        assertThat(host.getDiscardPile()).contains(ally);
        assertThat(seqOf(GameEvent.PLAY, tenacidad)).isNotNegative().isLessThan(seqOf(GameEvent.DESTROY, ally));
        assertThat(gems()).isEqualTo(8);
        if (room.getPrompt().getEffects() != null) accept(tenacidad);
        answer("lv");
        assertThat(room.getPrompt().getValidIds()).doesNotContain("a");
        answer("s2");
        stayBack();
        settle();
        assertThat(host.getField()).contains(levi).doesNotContain(tenacidad);
        assertThat(host.getDiscardPile()).contains(tenacidad);
        // Only Leviadra: 2 - 1 - 1
        assertThat(gems()).isEqualTo(8);
    }

    @Test
    void tenacidadLetsItsOwnerChooseTheTwoRecursosWhenThereAreMore() {
        CardSlot ally = allyWith("a", 3);
        CardSlot tenacidad = tenacidadInHand("tn");
        destroyedByTheOpponent(ally);
        answer(room.getPrompt(), room.getPrompt().getValidIds().get(0));
        Prompt p = room.getPrompt();
        assertThat(PromptPurpose.REPLACE_RESOURCES.is(p.getPurpose())).isTrue();
        assertThat(p.getMin()).isEqualTo(2);
        assertThat(p.getMax()).isEqualTo(2);
        assertThat(Answers.answer(room, "host", p.getId(), List.of("ar0", "ar0"), List.of())).isNotNull();
        assertThat(host.getHand()).contains(tenacidad);
        answer(room.getPrompt(), "ar0", "ar2");
        settle();
        assertThat(host.getTributeZone()).extracting(CardSlot::getInstanceId).contains("ar0", "ar2").doesNotContain("ar1");
        assertThat(host.getDiscardPile()).extracting(CardSlot::getInstanceId).contains("ar1", "a", "tn");
    }

    @Test
    void tenacidadIsNotOfferedWithFewerThanTwoRecursos() {
        CardSlot ally = allyWith("a", 1);
        CardSlot tenacidad = tenacidadInHand("tn");
        destroyedByTheOpponent(ally);
        settle();
        assertThat(host.getHand()).contains(tenacidad);
        assertThat(host.getDiscardPile()).contains(ally);
        assertThat(room.getTimeline()).noneMatch(e -> GameEvent.PLAY.equals(e.getType()));
    }

    @Test
    void tenacidadIsNotOfferedWhenItsEnJuegoWasAlreadyUsedThisTurn() {
        play(utility("t0", "Tenacidad de Hydra", 1, "G"));
        settle();
        CardSlot ally = allyWith("a", 2);
        CardSlot tenacidad = tenacidadInHand("tn");
        destroyedByTheOpponent(ally);
        assertThat(offered(tenacidad)).isFalse();
        assertThat(host.getHand()).contains(tenacidad);
        assertThat(host.getDiscardPile()).contains(ally);
    }

    @Test
    void tenacidadDeclinedStaysInTheHandAndTheAllyIsRemovedWithItsRecursos() {
        CardSlot ally = allyWith("a", 2);
        CardSlot tenacidad = tenacidadInHand("tn");
        destroyedByTheOpponent(ally);
        assertThat(offered(tenacidad)).isTrue();
        answer(room.getPrompt());
        settle();
        assertThat(host.getHand()).contains(tenacidad);
        assertThat(host.getTributeZone()).isEmpty();
        assertThat(host.getDiscardPile()).extracting(CardSlot::getInstanceId).contains("a", "ar0", "ar1");
    }

    @Test
    void tenacidadReactsToAnAllyDestroyedInAClashOnTheOpponentsTurn() {
        CardSlot ally = allyWith("a", 2);
        ally.setTapped(true);
        CardSlot tenacidad = tenacidadInHand("tn");
        onField(guest, enemy("en", 9));
        room.setCurrentTurnUserId("guest");
        room.setSharedCounter(0);
        assertThat(CombatRules.attackByPlayer(room, "guest", "en", "a")).isNull();
        for (int i = 0; i < 20 && !offered(tenacidad) && room.getCombat() != null; i++) {
            if (room.getPrompt() == null) Chain.advance(room);
            else answer(room.getPrompt());
        }
        assertThat(offered(tenacidad)).isTrue();
        answer(room.getPrompt(), room.getPrompt().getValidIds().get(0));
        settle();
        assertThat(room.getCombat()).isNull();
        assertThat(room.getPendingRemovals()).isEmpty();
        assertThat(host.getTributeZone()).extracting(CardSlot::getInstanceId).contains("ar0", "ar1");
        assertThat(host.getDiscardPile()).contains(ally, tenacidad);
    }

    @Test
    void tenacidadReactsToAnAllyReturnedToTheHand() {
        CardSlot ally = allyWith("a", 2);
        CardSlot tenacidad = tenacidadInHand("tn");
        assertThat(Removals.deferRemoval(room, ally, host, false, EffectEngine.CAUSE_EFFECT, "guest", null, null)).isTrue();
        Chain.advance(room);
        assertThat(offered(tenacidad)).isTrue();
        answer(room.getPrompt(), room.getPrompt().getValidIds().get(0));
        settle();
        assertThat(host.getHand()).contains(ally);
        assertThat(host.getTributeZone()).extracting(CardSlot::getInstanceId).contains("ar0", "ar1");
        assertThat(host.getDiscardPile()).contains(tenacidad);
    }

    @Test
    void twoCopiesOfTenacidadOnlyOneIsPlayedAsTheyShareTheLimit() {
        CardSlot first = allyWith("a", 4);
        CardSlot second = allyWith("b", 2);
        CardSlot t1 = tenacidadInHand("t1");
        CardSlot t2 = tenacidadInHand("t2");
        destroyedByTheOpponent(first, second);
        assertThat(offered(t1)).isTrue();
        assertThat(offered(t2)).isTrue();
        String id = room.getPrompt().getEffects().stream().filter(e -> e.sourceId().equals("t1")).findFirst().orElseThrow().effectId();
        answer(room.getPrompt(), id);
        answer(room.getPrompt(), "ar0", "ar1");
        settle();
        // The other copy could never activate its "En Juego" this turn: it is not offered, for this ally nor the next
        assertThat(host.getHand()).containsExactly(t2);
        assertThat(host.getDiscardPile()).contains(first, second, t1);
        assertThat(host.getTributeZone()).extracting(CardSlot::getInstanceId).containsExactlyInAnyOrder("ar0", "ar1");
    }

    @Test
    void afterTenacidadTheAllyCanStillBeSavedByAnotherReaction() {
        CardSlot ally = allyWith("a", 2);
        CardSlot guard = onField(host, card("gd", "Guardián", 1, 1, "G"));
        guard.setKeywords(new java.util.ArrayList<>(List.of("Protección [hydra]")));
        CardSlot tenacidad = tenacidadInHand("tn");
        destroyedByTheOpponent(ally);
        assertThat(offered(tenacidad)).isTrue();
        assertThat(room.getPrompt().getEffects()).hasSize(2);
        answer(room.getPrompt(), "tenacidad-de-hydra:en-mano@tn");
        assertThat(room.getPrompt().getEffects()).extracting(Prompt.OfferedEffect::effectId).containsExactly("proteccion@gd");
        answer(room.getPrompt(), "proteccion@gd");
        settle();
        assertThat(host.getField()).contains(ally);
        assertThat(ally.getResources()).isEmpty();
        assertThat(host.getDiscardPile()).contains(guard, tenacidad);
    }

    @Test
    void theBotAnswersTenacidadWithoutGettingStuck() {
        for (int resources : new int[] {2, 4}) {
            setUpTable();
            CardSlot ally = allyWith("a", resources);
            CardSlot tenacidad = tenacidadInHand("tn");
            host.getTributeZone().add(leviadra("lv"));
            onField(host, hydra("s2", "Dos", 2, 2, 4), BACK);
            destroyedByTheOpponent(ally);
            assertThat(offered(tenacidad)).isTrue();
            var bot = new com.drive.drive_manager.simulator.bot.HeuristicBot();
            for (int i = 0; i < 20 && room.getPrompt() != null; i++) {
                Prompt p = room.getPrompt();
                var move = bot.next(room, p.getPlayerId());
                assertThat(move).as(p.getTitle()).isNotNull();
                List<String> chosen = move.getStringList("chosen");
                assertThat(Answers.answer(room, p.getPlayerId(), p.getId(), chosen, List.of())).as(p.getTitle()).isNull();
            }
            assertThat(room.getPrompt()).isNull();
            assertThat(room.getPendingRemovals()).isEmpty();
            assertThat(host.getField()).doesNotContain(ally);
        }
    }
}
