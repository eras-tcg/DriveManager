package com.drive.drive_manager.simulator.engine;

import com.drive.drive_manager.simulator.room.CardSlot;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

import java.util.List;

import static com.drive.drive_manager.simulator.engine.TestTable.*;
import static org.assertj.core.api.Assertions.assertThat;

/** Cards that did not do what their current text says (compared with the metadata on 2027-01-01). */
@Tag("engine")
class CurrentCardTextTest extends CardBatchSupport {

    // ------------------------------------------------------------------ Heredado: una vez por turno

    @ParameterizedTest
    @ValueSource(strings = {"Dragón Delta", "Fadrake", "Dragón Carmesí", "Ddraig", "Saildreik", "Wyverno De Pantano"})
    void theInheritedAttackEffectIsUsedOncePerTurnByEachCard(String resource) {
        for (int i = 0; i < 12; i++) guest.getLifeStack().add(card("gx" + i, "Vida X" + i, 1, 1, "R"));
        for (int i = 0; i < 8; i++) onField(guest, card("en" + i, "Enemigo " + i, 1, 1, "R")).setTapped(true);
        for (int i = 0; i < 15; i++) host.getTributeZone().add(withClasses(card("dr" + i, "Dragón " + i, 1, 1, "G"), "dragón"));
        CardSlot first = holder("h1", resource);
        CardSlot second = holder("h2", resource);

        attack(first);
        assertThat(activations(first, resource)).isEqualTo(1);
        first.setTapped(false);
        attack(first);
        assertThat(activations(first, resource)).as("segundo ataque del mismo turno").isEqualTo(1);
        // "Una vez por turno", not "entre copias": another card with the same Recurso has its own
        attack(second);
        assertThat(activations(second, resource)).isEqualTo(1);
    }

    @Test
    void flamagonInheritedTakesAGreenCardOncePerTurn() {
        for (int i = 0; i < 6; i++) onField(guest, card("en" + i, "Enemigo " + i, 1, 1, "R")).setTapped(true);
        for (int i = 0; i < 3; i++) host.getTributeZone().add(card("gr" + i, "Verde " + i, 1, 1, "G"));
        CardSlot flamagon = holder("h1", "Flamagón");
        // Two other allies whose own effect destroys an enemy when they attack
        attack(onField(host, card("f1", "Fadrake", 3, 3, "G")));
        assertThat(activations(flamagon, "Flamagón")).isEqualTo(1);
        attack(onField(host, card("f2", "Fadrake", 3, 3, "G")));
        assertThat(activations(flamagon, "Flamagón")).isEqualTo(1);
        assertThat(host.getTributeZone()).hasSize(2);
    }

    // ------------------------------------------------------------------ Wyphound

    @Test
    void wyphoundInheritedOnlyPutsAGreenCardOnTop() {
        CardSlot red = card("rd", "Roja", 1, 1, "R");
        CardSlot green = card("gr", "Verde", 1, 1, "G");
        host.getTributeZone().addAll(List.of(red, green));
        CardSlot attacker = holder("h1", "Wyphound");
        assertThat(CombatRules.attackByPlayer(room, "host", "h1", null)).isNull();
        accept(attacker);
        assertThat(room.getPrompt().getValidIds()).containsExactly("gr");
        answer("gr");
        assertThat(host.getDeck().get(0)).isSameAs(green);
        assertThat(host.getTributeZone()).contains(red);
    }

    // ------------------------------------------------------------------ Hatchkin

    @Test
    void hatchkinNeedsFiveOtherDragons() {
        CardSlot hatchkin = onField(host, withClasses(card("ha", "Hatchkin", 1, 1, "G"), "dragón"));
        for (int i = 0; i < 4; i++) host.getTributeZone().add(withClasses(card("dr" + i, "Dragón " + i, 1, 1, "G"), "dragón"));
        assertThat(Removals.sacrificeByPlayer(room, "host", "ha")).isNull();
        assertThat(room.getPrompt()).isNull();
        assertThat(host.getTributeZone()).contains(hatchkin);
    }

    @Test
    void hatchkinReturnsExhaustedForFiveOtherDragons() {
        CardSlot hatchkin = onField(host, withClasses(card("ha", "Hatchkin", 1, 1, "G"), "dragón"));
        for (int i = 0; i < 5; i++) host.getTributeZone().add(withClasses(card("dr" + i, "Dragón " + i, 1, 1, "G"), "dragón"));
        assertThat(Removals.sacrificeByPlayer(room, "host", "ha")).isNull();
        accept(hatchkin);
        if (room.getPrompt() != null) {
            assertThat(room.getPrompt().getValidIds()).doesNotContain("ha");
            answer("dr0", "dr1", "dr2", "dr3", "dr4");
        }
        assertThat(host.getTributeZone()).isEmpty();
        assertThat(host.getField()).contains(hatchkin);
        assertThat(hatchkin.isTapped()).isTrue();
        assertThat(EffectEngine.inFrontLine(hatchkin)).isTrue();
    }

    // ------------------------------------------------------------------ Cazador K3

    @Test
    void cazadorK3TakesUpToTwoBlueCreaturesAndOneBlueStructure() {
        host.getDeck().addAll(0, List.of(card("b1", "Azul 1", 1, 1, "B"), card("b2", "Azul 2", 1, 1, "B"), card("b3", "Azul 3", 1, 1, "B"),
                structure("s1", "Estructura Azul", 1, "B"), withClasses(card("au", "Autómata Rojo", 1, 1, "R"), "autómata")));
        summon(card("ck", "Cazador K3", 1, 1, "B"));
        if (room.getPrompt().getValidIds().contains("ck")) answer("ck");
        assertThat(room.getPrompt().getValidIds()).containsExactlyInAnyOrder("b1", "b2", "b3");
        assertThat(room.getPrompt().getMax()).isEqualTo(2);
        answer("b1", "b2");
        assertThat(room.getPrompt().getValidIds()).containsExactly("s1");
        assertThat(room.getPrompt().getMax()).isEqualTo(1);
        answer("s1");
        assertThat(host.getHand()).extracting(CardSlot::getInstanceId).contains("b1", "b2", "s1");
        assertThat(host.getDeck().subList(host.getDeck().size() - 2, host.getDeck().size())).extracting(CardSlot::getInstanceId)
                .containsExactlyInAnyOrder("b3", "au");
        // "Luego: tributa 2 cartas de tu mano"
        assertThat(room.getPrompt().getMin()).isEqualTo(2);
    }

    @Test
    void cazadorK3SendsTheRestToTheBottomWithNothingToTake() {
        host.getDeck().addAll(0, List.of(card("r1", "Roja 1", 1, 1, "R"), card("r2", "Roja 2", 1, 1, "R"), card("r3", "Roja 3", 1, 1, "R"),
                card("r4", "Roja 4", 1, 1, "R"), card("r5", "Roja 5", 1, 1, "R")));
        int size = host.getDeck().size();
        summon(card("ck", "Cazador K3", 1, 1, "B"));
        drain();
        assertThat(host.getDeck()).hasSize(size);
        assertThat(host.getDeck().subList(size - 5, size)).extracting(CardSlot::getInstanceId)
                .containsExactlyInAnyOrder("r1", "r2", "r3", "r4", "r5");
    }

    // ------------------------------------------------------------------ Fibrax 1

    @Test
    void fibraxNeedsTwoLevelThreeMaterialsBesidesItsSummoner() {
        onField(host, card("su", "Invocador", 3, 3, "B"));
        fibraxInHand();
        assertThat(SpecialSummons.specialByPlayer(room, "host", "fx", "su")).isNotNull();
        onField(host, card("m1", "Material 1", 3, 3, "B"));
        inHand("lo", "Nivel 2", 2, 2, "B");
        assertThat(SpecialSummons.specialByPlayer(room, "host", "fx", "su")).isNotNull();
        assertThat(host.getHand()).extracting(CardSlot::getInstanceId).contains("fx");
    }

    @Test
    void fibraxIsSummonedWithMaterialsOfTheFieldAndTheHand() {
        CardSlot fibrax = summonFibrax();
        assertThat(host.getField()).containsExactly(fibrax);
        assertThat(fibrax.getMaterials()).extracting(CardSlot::getInstanceId).containsExactlyInAnyOrder("su", "m1", "m2");
    }

    // ------------------------------------------------------------------ Neocité

    @Test
    void neociteTakesABlueCardFromTheTributes() {
        CardSlot blue = card("bl", "Azul", 1, 1, "B");
        CardSlot red = card("rd", "Roja", 1, 1, "R");
        host.getTributeZone().addAll(List.of(blue, red));
        play(structure("ne", "Neocité", 1, "B"));
        for (int i = 0; i < 3 && room.getPrompt() != null; i++) {
            answer(room.getPrompt().getValidIds().contains("ne") ? "ne" : "bl");
        }
        assertThat(host.getHand()).contains(blue);
        assertThat(host.getTributeZone()).contains(red);
    }

    @Test
    void neociteExhaustsForAGemWhenABlueCreatureIsSummonedByAnEffect() {
        CardSlot neocite = onField(host, structure("ne", "Neocité", 1, "B"), BACK);
        int before = gems();
        summonByEffect(card("bl", "Azul", 1, 1, "B"), false);
        accept(neocite);
        assertThat(neocite.isTapped()).isTrue();
        assertThat(gems()).isEqualTo(before + 1);
    }

    @Test
    void neociteExhaustsForAGemAfterASpecialSummonWithoutReducingIt() {
        CardSlot neocite = onField(host, structure("ne", "Neocité", 1, "B"), BACK);
        int before = gems();
        CardSlot fibrax = summonFibrax();
        assertThat(host.getField()).contains(fibrax);
        assertThat(neocite.isTapped()).isFalse();
        assertThat(gems()).isEqualTo(before - 3);
        accept(neocite);
        assertThat(neocite.isTapped()).isTrue();
        assertThat(gems()).isEqualTo(before - 2);
    }

    @Test
    void neociteIsNotOfferedForOtherColorsNorForANormalSummon() {
        CardSlot neocite = onField(host, structure("ne", "Neocité", 1, "B"), BACK);
        summon(card("bl", "Azul", 1, 1, "B"));
        assertThat(room.getPrompt()).isNull();
        summonByEffect(card("rd", "Roja", 1, 1, "R"), false);
        assertThat(room.getPrompt()).isNull();
        assertThat(neocite.isTapped()).isFalse();
    }

    // ------------------------------------------------------------------

    /** A strong ally in the Línea frontal with that card as its Recurso. */
    private CardSlot holder(String id, String resource) {
        CardSlot c = onField(host, card(id, "Portador " + id, 4, 4, "G"));
        c.setStrength(20);
        c.getResources().add(card("r-" + id, resource, 1, 1, "G"));
        return c;
    }

    /** Attacks using every effect offered; the guest never answers with anything. */
    private void attack(CardSlot attacker) {
        assertThat(CombatRules.attackByPlayer(room, "host", attacker.getInstanceId(), null)).isNull();
        for (int i = 0; i < 40 && (room.getPrompt() != null || room.getCombat() != null); i++) {
            Prompt p = room.getPrompt();
            if (p == null) {
                Chain.advance(room);
                continue;
            }
            int n = "guest".equals(p.getPlayerId()) ? p.getMin() : Math.min(p.getValidIds().size(), Math.max(1, p.getMin()));
            assertThat(Answers.answer(room, p.getPlayerId(), p.getId(), p.getValidIds().subList(0, n), List.of())).isNull();
        }
        assertThat(room.getCombat()).isNull();
    }

    private long activations(CardSlot source, String resource) {
        return room.getEventLog().stream().filter(l -> GameEvent.EFFECT_ACTIVATED.equals(l.getKind())
                && source.getInstanceId().equals(l.getSourceId()) && resource.equals(l.getInheritedFromName())).count();
    }

    private CardSlot fibraxInHand() {
        CardSlot fibrax = inHand("fx", "Fibrax 1", 4, 4, "B");
        fibrax.setSpecialSummonKind("materialization");
        fibrax.setSpecialCost(3);
        fibrax.setRequirement("criatura nivel 3 + 2 materiales nivel 3 en tu campo o mano.");
        return fibrax;
    }

    private CardSlot summonFibrax() {
        onField(host, card("su", "Invocador", 3, 3, "B"));
        onField(host, card("m1", "Material 1", 3, 3, "B"));
        inHand("m2", "Material 2", 3, 3, "B");
        CardSlot fibrax = fibraxInHand();
        assertThat(SpecialSummons.specialByPlayer(room, "host", "fx", "su")).isNull();
        if (!host.getField().contains(fibrax)) answer("m1", "m2");
        return fibrax;
    }
}
