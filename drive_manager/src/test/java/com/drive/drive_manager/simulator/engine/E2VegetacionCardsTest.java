package com.drive.drive_manager.simulator.engine;

import com.drive.drive_manager.simulator.actions.TurnActions;
import com.drive.drive_manager.simulator.engine.effects.model.Action;
import com.drive.drive_manager.simulator.engine.effects.model.Selector;
import com.drive.drive_manager.simulator.room.CardSlot;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;

import java.util.List;

import static com.drive.drive_manager.simulator.engine.TestTable.*;
import static org.assertj.core.api.Assertions.assertThat;

/**
 * The [vegetación] cards of E2: Florrión (its new text), Mastiliondre, Rosilión (its inherited effect of 2026-12-31), Verene,
 * Hydra Diente de León and Paraíso Escondido. One test (or more) per printed effect.
 */
@Tag("cards")
@Tag("e2")
class E2VegetacionCardsTest extends CardBatchSupport {

    private static CardSlot creature(String id, String name, Integer cost, int level, int strength, String color, String... classes) {
        CardSlot c = withClasses(card(id, name, cost, level, color), classes);
        c.setStrength(strength);
        return c;
    }

    private static CardSlot enemy(String id, int strength) {
        return creature(id, "Enemigo " + id, 1, 1, strength, "B");
    }

    private void settle() {
        for (int i = 0; i < 40; i++) {
            Prompt p = room.getPrompt();
            if (p == null) {
                if (room.getCombat() == null) break;
                Chain.advance(room);
                continue;
            }
            Answers.answer(room, p.getPlayerId(), p.getId(), List.of(), List.of());
        }
    }

    // ------------------------------------------------------------------ G04 Florrión

    private static CardSlot florrion(String id) {
        return creature(id, "Florrión", 1, 1, 1, "G", "fauna", "vegetación");
    }

    @Test
    void florrionTakesOneSendsTheRestToTheTopAndDraws() {
        host.getDeck().addAll(0, List.of(creature("f1", "Fauna", 1, 1, 1, "G", "fauna"), card("r1", "Roja", 1, 1, "R"),
                structure("st", "Estructura", 1, "R")));
        summon(florrion("fl"));
        assertThat(room.getPrompt().getValidIds()).containsExactlyInAnyOrder("f1", "st");
        answer("st");
        // The rest: one choice, to the top (a card picked) or to the bottom (none)
        assertThat(room.getPrompt().getValidIds()).containsExactlyInAnyOrder("f1", "r1");
        answer("f1");
        settle();
        // "Luego: roba 1 carta": the top of the deck, one of the two sent there
        assertThat(host.getHand()).extracting(CardSlot::getInstanceId).contains("st", "f1");
        assertThat(host.getDeck().get(0).getInstanceId()).isEqualTo("r1");
    }

    @Test
    void florrionSendsTheRestToTheBottomAndStillDraws() {
        CardSlot oldTop = host.getDeck().get(0);
        host.getDeck().addAll(0, List.of(card("r1", "Roja", 1, 1, "R"), card("r2", "Roja Dos", 1, 1, "R"), card("r3", "Roja Tres", 1, 1, "R")));
        summon(florrion("fl"));
        // Nothing to take: only the choice of top or bottom (none picked: the bottom)
        answer();
        settle();
        assertThat(host.getHand()).contains(oldTop);
        assertThat(host.getDeck()).extracting(CardSlot::getInstanceId).endsWith("r1", "r2", "r3");
    }

    @Test
    void florrionAsAResourcePlaysAStructureWhenItsHolderIsLevelThree() {
        CardSlot holder = onField(host, creature("ho", "Portador", 3, 3, 6, "G"));
        CardSlot florrion = florrion("fl");
        holder.getResources().add(florrion);
        CardSlot st = structure("st", "Estructura Verde", 2, "G");
        host.getHand().add(st);
        int before = gems();
        assertThat(CombatRules.attackByPlayer(room, "host", "ho", null)).isNull();
        untilOffered(holder);
        accept(holder);
        answer("st");
        assertThat(host.getTributeZone()).contains(florrion);
        assertThat(host.getField()).contains(st);
        assertThat(gems()).isEqualTo(before - 1);
    }

    @Test
    void florrionAsAResourceIsNotOfferedUnderLevelThree() {
        CardSlot holder = onField(host, creature("ho", "Portador", 2, 2, 4, "G"));
        holder.getResources().add(florrion("fl"));
        host.getHand().add(structure("st", "Estructura Verde", 2, "G"));
        assertThat(CombatRules.attackByPlayer(room, "host", "ho", null)).isNull();
        Prompt p = room.getPrompt();
        assertThat(p == null || !p.getValidIds().contains("ho")).isTrue();
    }

    // ------------------------------------------------------------------ G21 Mastiliondre

    @Test
    void mastiliondreReactivatesOneGreenCardPerVegetationResource() {
        CardSlot mast = creature("ma", "Mastiliondre", 3, 4, 9, "G", "vegetación");
        mast.getResources().addAll(List.of(creature("v1", "Brote", 1, 1, 1, "G", "vegetación"),
                creature("v2", "Brote Dos", 1, 1, 1, "G", "vegetación"), creature("x1", "Fauna", 1, 1, 1, "G", "fauna")));
        CardSlot a = onField(host, structure("a", "Verde A", 1, "G"), BACK);
        CardSlot b = onField(host, structure("b", "Verde B", 2, "G"), BACK);
        CardSlot c = onField(host, structure("c", "Verde C", 2, "G"), BACK);
        CardSlot dear = onField(host, structure("d", "Verde Cara", 3, "G"), BACK);
        for (CardSlot s : List.of(a, b, c, dear)) s.setTapped(true);
        summon(mast);
        // Two [vegetación] Recursos: two of the exhausted Green cards of cost 2 or less
        assertThat(room.getPrompt().getValidIds()).containsExactlyInAnyOrder("a", "b", "c");
        assertThat(room.getPrompt().getMin()).isEqualTo(2);
        answer("a", "c");
        assertThat(a.isTapped()).isFalse();
        assertThat(c.isTapped()).isFalse();
        assertThat(b.isTapped()).isTrue();
        assertThat(dear.isTapped()).isTrue();
    }

    @Test
    void mastiliondreAsAResourceReactivatesUpToTwoGreenCardsWhenItsHolderAttacks() {
        CardSlot holder = onField(host, creature("ho", "Portador", 3, 3, 6, "G"));
        holder.getResources().add(creature("ma", "Mastiliondre", 3, 4, 9, "G", "vegetación"));
        CardSlot a = onField(host, structure("a", "Verde A", 1, "G"), BACK);
        a.setTapped(true);
        assertThat(CombatRules.attackByPlayer(room, "host", "ho", null)).isNull();
        // Mandatory: it resolves at once; the holder (cost 3) is not one of them
        assertThat(room.getPrompt().getValidIds()).containsExactly("a");
        answer("a");
        assertThat(a.isTapped()).isFalse();
    }

    // ------------------------------------------------------------------ G11 Rosilión

    @Test
    void rosilionExhaustsTwoGreenCardsToSummonAVegetationFromTheHand() {
        CardSlot a = onField(host, structure("a", "Verde A", 1, "G"), BACK);
        CardSlot b = onField(host, structure("b", "Verde B", 1, "G"), BACK);
        CardSlot veg = creature("vg", "Vegetal", 2, 2, 3, "G", "vegetación");
        host.getHand().add(veg);
        int before = gems();
        summon(creature("ro", "Rosilión", 2, 2, 4, "G", "vegetación"));
        untilOffered(host.getField().stream().filter(c -> "ro".equals(c.getInstanceId())).findFirst().orElseThrow());
        accept(host.getField().stream().filter(c -> "ro".equals(c.getInstanceId())).findFirst().orElseThrow());
        answer("a", "b");
        answer("vg");
        settle();
        assertThat(a.isTapped()).isTrue();
        assertThat(b.isTapped()).isTrue();
        assertThat(host.getField()).contains(veg);
        assertThat(gems()).isEqualTo(before - 2 - 1);
    }

    @Test
    void rosilionIsNotOfferedWithoutTwoActiveGreenCards() {
        // Only Rosilión itself is a Green card under your control
        onField(host, card("r", "Roja", 1, 1, "R"), BACK);
        host.getHand().add(creature("vg", "Vegetal", 2, 2, 3, "G", "vegetación"));
        summon(creature("ro", "Rosilión", 2, 2, 4, "G", "vegetación"));
        Prompt p = room.getPrompt();
        assertThat(p == null || !p.getValidIds().contains("ro")).isTrue();
    }

    @Test
    void rosilionIsNotOfferedWithoutAVegetationInTheHand() {
        // "puedes A para B" in the resolution: A is not done when B cannot be (designer ruling 2026-12-13)
        onField(host, structure("a", "Verde A", 1, "G"), BACK);
        onField(host, structure("b", "Verde B", 1, "G"), BACK);
        host.getHand().add(creature("fa", "Fauna", 2, 2, 3, "G", "fauna"));
        summon(creature("ro", "Rosilión", 2, 2, 4, "G", "vegetación"));
        Prompt p = room.getPrompt();
        assertThat(p == null || !p.getValidIds().contains("ro")).isTrue();
    }

    @Test
    void rosilionAsAResourceGivesReactivarToAVegetation() {
        CardSlot holder = onField(host, creature("ho", "Portador", 3, 3, 6, "G", "fauna", "vegetación"), BACK);
        holder.getResources().add(creature("rs", "Rosilión", 2, 2, 4, "G", "vegetación"));
        holder.setTapped(true);
        EffectEngine.refreshContinuous(room);
        assertThat(EffectEngine.keywords(holder)).contains("Reactivar");
        // At the start of the opponent's turn, and again the next one: it does not run out
        TurnActions.passTurn(room, "host");
        assertThat(holder.isTapped()).isFalse();
        settle();
        TurnActions.passTurn(room, "guest");
        settle();
        holder.setTapped(true);
        TurnActions.passTurn(room, "host");
        assertThat(holder.isTapped()).isFalse();
    }

    @Test
    void rosilionAsAResourceGivesNothingToACardThatIsNotAVegetation() {
        CardSlot holder = onField(host, creature("ho", "Portador", 3, 3, 6, "G", "fauna"), BACK);
        holder.getResources().add(creature("rs", "Rosilión", 2, 2, 4, "G", "vegetación"));
        holder.setTapped(true);
        EffectEngine.refreshContinuous(room);
        assertThat(EffectEngine.keywords(holder)).doesNotContain("Reactivar");
        TurnActions.passTurn(room, "host");
        assertThat(holder.isTapped()).isTrue();
    }

    @Test
    void rosilionOnTheFieldHasNoReactivarItself() {
        // It is an inherited effect: only the card that has Rosilión as a Recurso gets it
        CardSlot rosilion = onField(host, creature("ro", "Rosilión", 2, 2, 4, "G", "vegetación"), BACK);
        EffectEngine.refreshContinuous(room);
        assertThat(EffectEngine.keywords(rosilion)).doesNotContain("Reactivar");
    }

    @Test
    void rosilionAsAResourceNoLongerTriggersWhenItsHolderIsExhaustedByEffect() {
        CardSlot cylvaus = onField(host, withClasses(card("cy", "Cylvaus", 2, 2, "G"), "fauna"));
        CardSlot holder = onField(host, creature("ho", "Portador", 1, 1, 2, "G", "vegetación"), BACK);
        holder.getResources().add(creature("rs", "Rosilión", 2, 2, 4, "G", "vegetación"));
        CardSlot fodder = card("hf", "Descartable", 1, 1, "R");
        host.getHand().add(fodder);
        CardSlot green = creature("tg", "Verde En Tributos", 1, 1, 1, "G");
        host.getTributeZone().add(green);
        CardSlot evo = card("ev", "Evolución", 3, 3, "G");
        evo.setSpecialSummonKind("evolution");
        evo.setSpecialCost(2);
        evo.setRequirement("criatura nivel 2.");
        Req.program(evo);
        host.getHand().add(evo);
        // Cylvaus's payment exhausts the holder: by effect of a card
        assertThat(SpecialSummons.specialByPlayer(room, "host", "ev", cylvaus.getInstanceId())).isNull();
        answer("ho");
        assertThat(holder.isTapped()).isTrue();
        // The text until 2026-12-31 was offered here
        for (int i = 0; i < 20 && room.getPrompt() != null; i++) {
            Prompt p = room.getPrompt();
            assertThat(p.getValidIds()).doesNotContain("ho");
            Answers.answer(room, p.getPlayerId(), p.getId(), List.of(), List.of());
        }
        assertThat(host.getHand()).contains(fodder);
        assertThat(host.getTributeZone()).contains(green);
    }

    @Test
    void exhaustedToPayAnEffectsCostIsNotExhaustedByEffect() {
        // Guardia Legionario's cost exhausts its partner: to activate an effect, not by effect (designer ruling 2026-12-13)
        CardEffects.register("agotable de prueba", new EffectScript("agotable-prueba:todos-los-turnos", EffectScript.Moment.ON_EVENT, false,
                "Todos Los Turnos", "Si esta carta es agotada por efecto: puedes ganar 1 gema.", List.of(),
                List.of(new EffectStep.Do(new Action.Gems(Amount.fixed(1)))),
                new Condition.Happened("TAP", Condition.Side.ANY, Condition.Side.ANY, true, null, null, null, true, List.of(), null),
                "field", false, EffectScript.Limit.NONE));
        CardSlot guardia = onField(host, creature("gl", "Guardia Legionario", 1, 1, 2, "R", "armada", "legionario"), BACK);
        CardSlot partner = onField(host, creature("pa", "Agotable De Prueba", 1, 1, 2, "G", "legionario"), BACK);
        host.getHand().add(creature("rd", "Roja", 3, 2, 5, "R"));
        String script = Chain.activatable(room, "host").stream()
                .filter(a -> "gl".equals(a.instanceId())).map(Chain.Activatable::scriptId).findFirst().orElseThrow();
        assertThat(Chain.activateByPlayer(room, "host", "gl", script)).isNull();
        answer("pa");
        assertThat(partner.isTapped()).isTrue();
        for (int i = 0; i < 10 && room.getPrompt() != null; i++) {
            Prompt p = room.getPrompt();
            assertThat(p.getValidIds()).doesNotContain("pa");
            if (p.getValidIds().contains("rd")) answer("rd");
            else Answers.answer(room, p.getPlayerId(), p.getId(), List.of(), List.of());
        }
        assertThat(guardia.isTapped()).isTrue();
    }

    // ------------------------------------------------------------------ G15 Verene

    private static CardSlot verene() {
        CardSlot c = creature("ve", "Verene", 2, 3, 6, "G", "fauna", "vegetación");
        c.setSpecialSummonKind("evolution");
        c.setSpecialCost(1);
        c.setRequirement("criatura nivel 2.");
        return c;
    }

    private void structures(int count, String color) {
        for (int i = 0; i < count; i++) onField(host, structure("s" + color + i, "Estructura " + color + i, 1, color), BACK);
    }

    /** Exhausted creatures "x0", "x1"… of the host. */
    private void exhausted(int count) {
        for (int i = 0; i < count; i++) onField(host, creature("x" + i, "Agotado " + i, 1, 1, 2, "R"), BACK).setTapped(true);
    }

    private boolean hasReactivar(CardSlot card) {
        return EffectEngine.keywords(card).contains("Reactivar");
    }

    /** How many times Verene's effect was activated. */
    private long vereneActivations() {
        return room.getTimeline().stream()
                .filter(e -> GameEvent.EFFECT_ACTIVATED.equals(e.getType()) && "verene:en-invocacion".equals(e.getData().get("scriptId"))).count();
    }

    @Test
    void vereneWithFewerThanTwoGreenStructuresStillActivatesAndLosesTheGem() {
        // Designer, 2026-12-31 (CAS-034): "por cada 2" holds with none too; that part does nothing and "Luego, …" goes on
        for (int count = 0; count <= 1; count++) {
            setUpTable();
            structures(count, "G");
            // Not Green, and Green but not a structure: they do not count
            structures(3, "R");
            onField(host, creature("gc", "Criatura Verde", 1, 1, 2, "G"), BACK);
            // Nor the opponent's
            onField(guest, structure("gs1", "Verde Rival", 1, "G"), BACK);
            onField(guest, structure("gs2", "Verde Rival Dos", 1, "G"), BACK);
            int before = gems();
            summon(verene());
            // Nothing to choose: nothing is asked
            assertThat(room.getPrompt()).as(count + " estructuras Verdes").isNull();
            assertThat(vereneActivations()).isEqualTo(1);
            assertThat(host.getField()).noneMatch(this::hasReactivar);
            assertThat(gems()).isEqualTo(before - 2 - 1);
        }
    }

    @Test
    void vereneWithoutGreenStructuresLosesNothingWithFiveExhaustedAllies() {
        exhausted(5);
        int before = gems();
        summon(verene());
        assertThat(room.getPrompt()).isNull();
        assertThat(vereneActivations()).isEqualTo(1);
        assertThat(host.getField()).noneMatch(this::hasReactivar);
        assertThat(gems()).isEqualTo(before - 2);
    }

    @Test
    void vereneActivatedWithTwoGreenStructuresAndResolvedWithOneStillLosesTheGem() {
        structures(2, "G");
        // Another mandatory effect of the same summon, chained after Verene's: it resolves first and takes one of the structures
        CardEffects.register("recolector de prueba", new EffectScript("recolector-prueba:todos-los-turnos", EffectScript.Moment.ON_EVENT, true,
                "Todos Los Turnos", "Si una criatura es invocada: tributa 1 de tus estructuras.", List.of(),
                List.of(new EffectStep.Do(new Action.Move(Selector.yours("field", CardFilter.any().asStructure(), 1), "tributeZone", false, null, false))),
                new Condition.Happened(GameEvent.NORMAL_SUMMON, Condition.Side.ANY, Condition.Side.ANY, false, null, null, null, false, List.of(), null),
                "field", false, EffectScript.Limit.NONE));
        onField(host, creature("rc", "Recolector De Prueba", 1, 1, 2, "R"), BACK);
        int before = gems();
        summon(verene());
        // Both are mandatory: Verene's goes in first (Cadena 1)
        assertThat(room.getPrompt().getValidIds()).containsExactlyInAnyOrder("ve", "rc");
        answer("ve");
        assertThat(vereneActivations()).isEqualTo(1);
        assertThat(room.getPrompt().getValidIds()).containsExactlyInAnyOrder("sG0", "sG1");
        answer("sG0");
        assertThat(host.getField()).filteredOn(c -> "structure".equals(c.getCardType())).hasSize(1);
        assertThat(room.getPrompt()).isNull();
        assertThat(room.getChain()).isEmpty();
        assertThat(host.getField()).noneMatch(this::hasReactivar);
        assertThat(gems()).isEqualTo(before - 2 - 1);
    }

    @Test
    void vereneWithNoAllyLeftToChooseWhenItResolvesStillLosesTheGem() {
        structures(2, "G");
        // Chained after Verene's, it returns her to the hand first: no ally is left to choose, and "Luego, …" does not depend on it (11.1.3)
        CardEffects.register("devolvedor de prueba", new EffectScript("devolvedor-prueba:todos-los-turnos", EffectScript.Moment.ON_EVENT, true,
                "Todos Los Turnos", "Si una criatura es invocada: sube a tu mano 1 de tus criaturas.", List.of(),
                List.of(new EffectStep.Do(new Action.Move(Selector.yours("field", CardFilter.creatures(), 1), "hand", false, null, false))),
                new Condition.Happened(GameEvent.NORMAL_SUMMON, Condition.Side.ANY, Condition.Side.ANY, false, null, null, null, false, List.of(), null),
                "field", false, EffectScript.Limit.NONE));
        onField(host, structure("dv", "Devolvedor De Prueba", 1, "R"), BACK);
        CardSlot verene = verene();
        int before = gems();
        summon(verene);
        answer("ve");
        if (room.getPrompt() != null) answer("ve");
        assertThat(host.getHand()).contains(verene);
        assertThat(room.getPrompt()).isNull();
        assertThat(room.getChain()).isEmpty();
        assertThat(vereneActivations()).isEqualTo(1);
        assertThat(gems()).isEqualTo(before - 2 - 1);
    }

    @Test
    void vereneWithTwoOrThreeGreenStructuresGivesReactivarToOneAlly() {
        for (int count = 2; count <= 3; count++) {
            setUpTable();
            structures(count, "G");
            structures(1, "R");
            CardSlot ally = onField(host, creature("al", "Aliado", 2, 2, 4, "R"), BACK);
            onField(guest, enemy("en", 3));
            CardSlot verene = verene();
            summon(verene);
            // Mandatory; any of your creatures, Verene too, never a structure nor an enemy
            assertThat(room.getPrompt().getValidIds()).containsExactlyInAnyOrder("al", "ve");
            assertThat(room.getPrompt().getMin()).isEqualTo(1);
            assertThat(room.getPrompt().getMax()).isEqualTo(1);
            answer("al");
            settle();
            assertThat(hasReactivar(ally)).isTrue();
            assertThat(hasReactivar(verene)).isFalse();
        }
    }

    @Test
    void vereneWithFourGreenStructuresGivesReactivarToTwoAllies() {
        structures(4, "G");
        CardSlot a = onField(host, creature("a", "Aliado A", 2, 2, 4, "R"), BACK);
        CardSlot b = onField(host, creature("b", "Aliado B", 2, 2, 4, "R"));
        CardSlot verene = verene();
        summon(verene);
        // Twice, and the same ally may be chosen both times: one or two different allies
        assertThat(room.getPrompt().getMin()).isEqualTo(1);
        assertThat(room.getPrompt().getMax()).isEqualTo(2);
        answer("a", "ve");
        settle();
        assertThat(hasReactivar(a)).isTrue();
        assertThat(hasReactivar(verene)).isTrue();
        assertThat(hasReactivar(b)).isFalse();
    }

    @Test
    void vereneWithFourGreenStructuresMayChooseTheSameAllyTwice() {
        structures(4, "G");
        CardSlot ally = onField(host, creature("al", "Aliado", 2, 2, 4, "R"), BACK);
        CardSlot verene = verene();
        summon(verene);
        answer("al");
        settle();
        assertThat(hasReactivar(ally)).isTrue();
        assertThat(hasReactivar(verene)).isFalse();
    }

    @Test
    void vereneGivesReactivarUntilTheEndOfTheOpponentsNextTurn() {
        structures(2, "G");
        CardSlot ally = onField(host, creature("al", "Aliado", 2, 2, 4, "R"), BACK);
        CardSlot other = onField(host, creature("ot", "Otro", 2, 2, 4, "R"), BACK);
        ally.setTapped(true);
        other.setTapped(true);
        summon(verene());
        answer("al");
        settle();
        // Only at the start of the opponent's turn
        assertThat(ally.isTapped()).isTrue();
        TurnActions.passTurn(room, "host");
        assertThat(ally.isTapped()).isFalse();
        assertThat(other.isTapped()).isTrue();
        settle();
        // It lasts the whole opponent's turn, and ends with it
        assertThat(hasReactivar(ally)).isTrue();
        TurnActions.passTurn(room, "guest");
        settle();
        assertThat(hasReactivar(ally)).isFalse();
        ally.setTapped(true);
        TurnActions.passTurn(room, "host");
        assertThat(ally.isTapped()).isTrue();
    }

    @Test
    void vereneLosesAGemWithFewerThanFiveExhaustedAllies() {
        for (int count = 4; count <= 6; count++) {
            setUpTable();
            structures(2, "G");
            // Exhausted structures and enemies are not allies
            host.getField().forEach(c -> c.setTapped(true));
            onField(guest, enemy("en", 3)).setTapped(true);
            exhausted(count);
            int before = gems();
            // Verene enters active: she is not one of the exhausted ones
            summon(verene());
            answer("x0");
            settle();
            assertThat(gems()).as(count + " aliados agotados").isEqualTo(before - 2 - (count < 5 ? 1 : 0));
        }
    }

    @Test
    void vereneCountsHerselfAmongTheExhaustedAllies() {
        // "aliados" includes the creature whose effect it is (designer, 2026-12-31)
        for (boolean tapped : new boolean[]{true, false}) {
            setUpTable();
            structures(2, "G");
            exhausted(4);
            CardSlot summoner = onField(host, creature("su", "Invocador", 2, 2, 4, "G"), BACK);
            summoner.setTapped(tapped);
            CardSlot verene = verene();
            host.getHand().add(verene);
            int before = gems();
            assertThat(SpecialSummons.specialByPlayer(room, "host", "ve", "su")).isNull();
            answer();
            answer("x0");
            settle();
            // She has her summoner's state
            assertThat(verene.isTapped()).isEqualTo(tapped);
            assertThat(gems()).isEqualTo(before - 1 - (tapped ? 0 : 1));
        }
    }

    @Test
    void vereneLosesOnlyOneGemWithFourGreenStructures() {
        structures(4, "G");
        exhausted(2);
        int before = gems();
        summon(verene());
        answer("x0", "x1");
        settle();
        // "Luego," comes once, after all the allies were chosen
        assertThat(gems()).isEqualTo(before - 2 - 1);
    }

    @Test
    void vereneLosesTheGemWithNoneLeft() {
        structures(2, "G");
        room.setSharedCounter(-2);
        CardSlot verene = verene();
        summon(verene);
        assertThat(gems()).isZero();
        answer("ve");
        settle();
        // The Contador moves to the opponent's side, as any other gem paid without having it
        assertThat(gems()).isEqualTo(-1);
        assertThat(hasReactivar(verene)).isTrue();
    }

    @Test
    void vereneEvolvedFromRosilionUsesItsEffectAndHasReactivarFromIt() {
        structures(2, "G");
        exhausted(5);
        CardSlot rosilion = onField(host, creature("ro", "Rosilión", 2, 2, 4, "G", "vegetación"), BACK);
        CardSlot verene = verene();
        host.getHand().add(verene);
        int before = gems();
        assertThat(SpecialSummons.specialByPlayer(room, "host", "ve", "ro")).isNull();
        // The move up of a special summon, first: declined
        assertThat(room.getPrompt().getInstruction()).containsIgnoringCase("línea frontal");
        answer();
        assertThat(room.getPrompt().getValidIds()).containsExactlyInAnyOrder("x0", "x1", "x2", "x3", "x4", "ve");
        answer("x0");
        settle();
        assertThat(gems()).isEqualTo(before - 1);
        assertThat(verene.getResources()).contains(rosilion);
        // Not chosen, but Verene is [vegetación]: what Rosilión gives as a Recurso
        assertThat(hasReactivar(verene)).isTrue();
    }

    // ------------------------------------------------------------------ G22 Hydra Diente de León

    @Test
    void hydraDienteDeLeonExhaustsGreenCardsToLowerItsCostThenDestroysBySumOfStrength() {
        CardSlot g1 = onField(host, creature("g1", "Verde Uno", 1, 1, 2, "G"), BACK);
        CardSlot g2 = onField(host, creature("g2", "Verde Dos", 1, 1, 2, "G"), BACK);
        onField(host, creature("g3", "Verde Tres", 1, 1, 2, "G"), BACK);
        CardSlot e3 = onField(guest, enemy("e3", 3), FRONT);
        CardSlot e5 = onField(guest, enemy("e5", 5), FRONT);
        CardSlot e7 = onField(guest, enemy("e7", 7), FRONT);
        CardSlot hydra = creature("hy", "Hydra Diente De León", 8, 4, 13, "G", "vegetación", "hydra");
        host.getHand().add(hydra);
        int before = gems();
        assertThat(Summons.normalSummon(room, "host", "hy", 50.0, 75.0)).isNull();
        // "puedes agotar tantas cartas Verdes bajo tu control como quieras"
        assertThat(room.getPrompt().getValidIds()).containsExactlyInAnyOrder("g1", "g2", "g3");
        answer("g1", "g2");
        assertThat(host.getField()).contains(hydra);
        assertThat(g1.isTapped()).isTrue();
        assertThat(g2.isTapped()).isTrue();
        assertThat(gems()).isEqualTo(before - 6);
        assertThat(EffectEngine.inFrontLine(hydra)).isTrue();
        // Two creatures exhausted on the field: up to 4 + 2 × 2 = 8 in strength
        assertThat(room.getPrompt().getValidIds()).containsExactlyInAnyOrder("e3", "e5", "e7");
        assertThat(Answers.answer(room, "host", room.getPrompt().getId(), List.of("e3", "e7"), List.of())).isNotNull();
        answer("e3", "e5");
        settle();
        assertThat(guest.getField()).doesNotContain(e3, e5).contains(e7);
    }

    @Test
    void hydraDienteDeLeonWithNothingExhaustedDestroysUpToFour() {
        CardSlot e3 = onField(guest, enemy("e3", 3), FRONT);
        CardSlot e5 = onField(guest, enemy("e5", 5), FRONT);
        CardSlot hydra = creature("hy", "Hydra Diente De León", 8, 4, 13, "G", "vegetación", "hydra");
        summon(hydra);
        assertThat(room.getPrompt().getValidIds()).containsExactly("e3");
        answer("e3");
        settle();
        assertThat(guest.getField()).doesNotContain(e3).contains(e5);
    }

    @Test
    void hydraDienteDeLeonLowersItsCostWhenSummonedByEffectToo() {
        CardSlot g1 = onField(host, creature("g1", "Verde Uno", 1, 1, 2, "G"), BACK);
        CardSlot g2 = onField(host, creature("g2", "Verde Dos", 1, 1, 2, "G"), BACK);
        CardSlot hydra = creature("hy", "Hydra Diente De León", 8, 4, 13, "G", "vegetación", "hydra");
        // An effect that summons it paying its cost
        CardEffects.register("invocador pagando", new EffectScript("invocador-pagando:en-invocacion", EffectScript.Moment.ON_SUMMON, true,
                "En Invocación", "Invoca 1 criatura de tu mano.",
                List.of(Compose.summonFromZone("hand", CardFilter.creatures().named(hydra.getCardName()), 0))));
        host.getHand().addAll(List.of(hydra, card("ip", "Invocador Pagando", 0, 1, "R")));
        int before = gems();
        assertThat(Summons.normalSummon(room, "host", "ip", 50.0, 75.0)).isNull();
        answer("hy");
        // Its own modifier, asked on the summon by effect
        assertThat(room.getPrompt().getValidIds()).containsExactlyInAnyOrder("g1", "g2");
        answer("g1", "g2");
        assertThat(host.getField()).contains(hydra);
        assertThat(g1.isTapped()).isTrue();
        assertThat(g2.isTapped()).isTrue();
        assertThat(gems()).isEqualTo(before - 6);
    }

    // ------------------------------------------------------------------ G23 Paraíso Escondido

    private static CardSlot paraiso(String id) {
        return structure(id, "Paraíso Escondido", 1, "G");
    }

    @Test
    void paraisoEscondidoTributesFourAndTakesAGreenTribute() {
        host.getDeck().addAll(0, List.of(card("r1", "Roja", 1, 1, "R"), creature("v1", "Verde", 1, 1, 1, "G"),
                card("r2", "Roja Dos", 1, 1, "R"), card("r3", "Roja Tres", 1, 1, "R")));
        play(paraiso("pe"));
        assertThat(room.getPrompt().getValidIds()).containsExactly("v1");
        answer("v1");
        settle();
        assertThat(host.getHand()).extracting(CardSlot::getInstanceId).contains("v1");
        assertThat(host.getTributeZone()).extracting(CardSlot::getInstanceId).contains("r1", "r2", "r3");
    }

    @Test
    void paraisoEscondidoGainsAGemWhenAGreenCardsEffectExhaustsIt() {
        CardSlot pe = onField(host, paraiso("pe"), BACK);
        onField(host, structure("b", "Verde B", 1, "G"), BACK);
        host.getHand().add(creature("vg", "Vegetal", 2, 2, 3, "G", "vegetación"));
        CardSlot rosilion = creature("ro", "Rosilión", 2, 2, 4, "G", "vegetación");
        int before = gems();
        summon(rosilion);
        untilOffered(rosilion);
        accept(rosilion);
        answer("pe", "b");
        answer("vg");
        settle();
        assertThat(pe.isTapped()).isTrue();
        // Rosilión 2, the [vegetación] 2 − 1, and 1 gem back
        assertThat(gems()).isEqualTo(before - 2 - 1 + 1);
    }

    @Test
    void paraisoEscondidoGainsAGemWhenExhaustedToPayAGreenCardsCost() {
        onField(host, withClasses(card("cy", "Cylvaus", 2, 2, "G"), "fauna"));
        CardSlot pe = onField(host, paraiso("pe"), BACK);
        CardSlot evo = card("ev", "Evolución", 3, 3, "G");
        evo.setSpecialSummonKind("evolution");
        evo.setSpecialCost(2);
        evo.setRequirement("criatura nivel 2.");
        Req.program(evo);
        host.getHand().add(evo);
        int before = gems();
        assertThat(SpecialSummons.specialByPlayer(room, "host", "ev", "cy")).isNull();
        answer("pe");
        settle();
        assertThat(pe.isTapped()).isTrue();
        assertThat(gems()).isEqualTo(before - 1 + 1);
    }

    @Test
    void paraisoEscondidoGainsNothingWhenExhaustedOtherwise() {
        // Exhausted to pay a Red card's cost ("puedes agotar 1 carta bajo tu control para reducir el coste especial en 1")
        CostModifiers.register("pagador rojo de prueba", new CostModifiers.CostModifier("Turno Aliado", CostModifiers.Event.SPECIAL_SUMMON,
                java.util.Set.of(), CostModifiers.Holder.SUMMONER, false, null, CostModifiers.Payment.tapCard(CardFilter.any()), 1));
        onField(host, card("pr", "Pagador Rojo De Prueba", 2, 2, "R"));
        CardSlot pe = onField(host, paraiso("pe"), BACK);
        CardSlot evo = card("ev", "Evolución", 3, 3, "R");
        evo.setSpecialSummonKind("evolution");
        evo.setSpecialCost(2);
        evo.setRequirement("criatura nivel 2.");
        Req.program(evo);
        host.getHand().add(evo);
        int before = gems();
        assertThat(SpecialSummons.specialByPlayer(room, "host", "ev", "pr")).isNull();
        answer("pe");
        settle();
        assertThat(pe.isTapped()).isTrue();
        assertThat(gems()).isEqualTo(before - 1);
    }
}
