package com.drive.drive_manager.simulator.engine;

import com.drive.drive_manager.simulator.room.CardSlot;
import com.drive.drive_manager.simulator.room.GameAction;
import com.drive.drive_manager.simulator.room.GameRoom;
import com.drive.drive_manager.simulator.room.GameStateUpdate;
import com.drive.drive_manager.simulator.room.PlayerState;
import com.drive.drive_manager.simulator.room.RoomService;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.function.Function;

import static com.drive.drive_manager.simulator.engine.TestTable.*;
import static org.assertj.core.api.Assertions.assertThat;

/**
 * The end phase in rounds (designer, 2026-11-29): each round chains the active player's mandatory end-of-turn effects, the
 * opponent's mandatory ones, the active player's optional ones and the opponent's optional ones, and resolves the chain;
 * when something was chained, another round asks again; the phase ends with a round that chains nothing. Played through
 * the room (ENTER_END_PHASE and RESOLVE_PROMPT), as a player would.
 */
@Tag("engine")
class EndPhaseRoundsTest {

    // Guardia Del Muro starts exhausted in these tests: "puedes tributar 1 aliado para reactivar esta carta" is offered only with
    // something to reactivate (designer ruling 2026-12-13, "puedes A para B")

    private final RoomService service = new RoomService();
    private GameRoom room;
    private PlayerState host;
    private PlayerState guest;

    @BeforeEach
    void setUp() {
        room = service.createRoom();
        host = new PlayerState("host", "Ana");
        guest = new PlayerState("guest", "Beto");
        room.getPlayers().put("host", host);
        room.getPlayers().put("guest", guest);
        room.setStatus(GameRoom.RoomStatus.IN_PROGRESS);
        room.setCurrentTurnUserId("host");
        room.setCurrentPhase("MAIN");
        room.setSharedCounter(-3);
        host.setResourceCount(3);
        guest.setResourceCount(3);
        host.setDeck(deck("hd", 8));
        guest.setDeck(deck("gd", 8));
        for (int i = 1; i <= 8; i++) {
            host.getLifeStack().add(card("hl" + i, "Vida H" + i, 1, 1, "R"));
            guest.getLifeStack().add(card("gl" + i, "Vida G" + i, 1, 1, "R"));
        }
    }

    @Test
    void eachRoundChainsMandatoryThenOptionalActivePlayerFirst() {
        CardSlot fogler = onField(host, card("fog", "Fogler", 1, 1, "G"));
        fogler.setTapped(true);
        onField(host, card("gm", "Guardia Del Muro", 2, 2, "W")).setTapped(true);
        onField(host, card("ally", "Aliado", 1, 1, "W"), BACK);
        onField(guest, utility("tv", "Trampa Vegetal"));
        onField(guest, card("apo", "Apostol De La Ruina", 3, 3, "P"));
        for (int i = 1; i <= 20; i++) guest.getTributeZone().add(card("vt" + i, "Violeta " + i, 1, 1, "P"));

        assertThat(act("host", "ENTER_END_PHASE").getError()).isNull();
        play(p -> first(p));

        // Rule 11.7.0.5 within the round: mandatory of the active player, mandatory of the opponent, then the optional ones
        assertThat(activated()).containsExactly("Fogler", "Trampa Vegetal", "Guardia Del Muro", "Apostol De La Ruina");
        assertThat(fogler.isTapped()).isFalse();
        // Round 2 found nothing left to activate (each one is "una vez por turno"): the turn passed
        assertThat(turnEnds()).isEqualTo(2);
        assertThat(room.getCurrentTurnUserId()).isEqualTo("guest");
    }

    @Test
    void aDeclinedOptionalEffectIsAskedAgainWhileSomethingWasChained() {
        CardSlot fogler = onField(host, card("fog", "Fogler", 1, 1, "G"));
        fogler.setTapped(true);
        onField(host, card("gm", "Guardia Del Muro", 2, 2, "W")).setTapped(true);
        onField(host, card("ally", "Aliado", 1, 1, "W"), BACK);

        int[] offers = {0};
        assertThat(act("host", "ENTER_END_PHASE").getError()).isNull();
        play(p -> {
            if (p.getValidIds().contains("gm") && PromptPurpose.OPTIONAL.id().equals(p.getPurpose())) {
                offers[0]++;
                return List.of();
            }
            return first(p);
        });

        // Round 1 chained Fogler (mandatory) and Guardia was declined; round 2 asked for Guardia again, declined again:
        // nothing chained, the phase ended. Fogler, chained in round 1, did not trigger again: "una vez por turno" (its limit)
        assertThat(offers[0]).isEqualTo(2);
        assertThat(activated()).containsExactly("Fogler");
        assertThat(turnEnds()).isEqualTo(2);
        assertThat(room.getCurrentTurnUserId()).isEqualTo("guest");
    }

    @Test
    void anEndPhaseThatChainsNothingHasOneRound() {
        onField(host, card("gm", "Guardia Del Muro", 2, 2, "W")).setTapped(true);
        onField(host, card("ally", "Aliado", 1, 1, "W"), BACK);

        assertThat(act("host", "ENTER_END_PHASE").getError()).isNull();
        play(p -> List.of());

        assertThat(activated()).isEmpty();
        assertThat(turnEnds()).isEqualTo(1);
        assertThat(room.getCurrentTurnUserId()).isEqualTo("guest");
    }

    @Test
    void twoBallestasChainedTheSecondAttacksAndTheFirstFindsACombat() {
        onField(host, card("b1", "Ballesta Montada", 3, 3, "W"));
        onField(host, card("b2", "Ballesta Montada", 3, 3, "W"));

        assertThat(act("host", "ENTER_END_PHASE").getError()).isNull();
        // The first one offered is chained, and the other one is offered at once: it is chained too
        play(p -> first(p));

        assertThat(activated()).containsExactly("Ballesta Montada", "Ballesta Montada");
        // Link 2 resolved first and attacked; link 1 failed: a combat was going on
        assertThat(attacks()).isEqualTo(1);
        assertThat(String.valueOf(room.getEventLog())).contains("ya hay un combate en curso");
        // Both were chained in round 1 (each copy "una vez por turno"): round 2 had nothing, the turn passed
        assertThat(turnEnds()).isEqualTo(2);
        assertThat(room.getCurrentTurnUserId()).isEqualTo("guest");
    }

    @Test
    void aBallestaNotChainedInTheFirstRoundCanAttackInTheNextOne() {
        onField(host, card("b1", "Ballesta Montada", 3, 3, "W"));
        onField(host, card("b2", "Ballesta Montada", 3, 3, "W"));

        boolean[] chainedOne = {false};
        assertThat(act("host", "ENTER_END_PHASE").getError()).isNull();
        play(p -> {
            // Round 1: chains one Ballesta and passes on the other one
            if (PromptPurpose.OPTIONAL.id().equals(p.getPurpose()) && p.getValidIds().size() == 1 && chainedOne[0]
                    && attacks() == 0) return List.of();
            if (PromptPurpose.OPTIONAL.id().equals(p.getPurpose())) chainedOne[0] = true;
            return first(p);
        });

        // Round 1: one attack; round 2: the other one was asked again and attacked; round 3: nothing left
        assertThat(activated()).containsExactly("Ballesta Montada", "Ballesta Montada");
        assertThat(attacks()).isEqualTo(2);
        assertThat(turnEnds()).isEqualTo(3);
        assertThat(room.getCurrentTurnUserId()).isEqualTo("guest");
    }

    @Test
    void aDelayedEffectIsMarkedAsSuchInTheEndPhase() {
        // A delayed effect is marked as such: its link (PendingEffect.delayed), its activation (data "delayed") and the history
        CardSlot fogler = onField(host, card("fog", "Fogler", 1, 1, "G"));
        fogler.setTapped(true);
        CardSlot segador = onField(host, card("seg", "Segador De Almas", 1, 1, "P"));
        delayed("host", "seg");
        assertThat(act("host", "ENTER_END_PHASE").getError()).isNull();
        play(p -> first(p));
        assertThat(host.getTributeZone()).contains(segador);
        assertThat(room.getTimeline()).anyMatch(e -> GameEvent.EFFECT_ACTIVATED.equals(e.getType()) && Boolean.TRUE.equals(e.getData().get("delayed")));
        assertThat(room.getTimeline()).anyMatch(e -> GameEvent.EFFECT_RESOLVED.equals(e.getType()) && e.getData() != null
                && Boolean.TRUE.equals(e.getData().get("delayed")));
        assertThat(String.valueOf(room.getEventLog())).contains("se activa el efecto diferido");
    }

    @Test
    void theTurnPlayerChoosesBetweenADelayedEffectAndTheRegularOnesEachInItsOwnChain() {
        // Designer, 2026-11-29 (as in Yu-Gi-Oh): apply a delayed effect or chain the regular ones; they are never combined
        for (String first : List.of("regular", "seg")) {
            setUp();
            CardSlot fogler = onField(host, card("fog", "Fogler", 1, 1, "G"));
            fogler.setTapped(true);
            CardSlot segador = onField(host, card("seg", "Segador De Almas", 1, 1, "P"));
            delayed("host", "seg");
            assertThat(act("host", "ENTER_END_PHASE").getError()).isNull();
            boolean[] asked = {false};
            play(p -> {
                if (PromptPurpose.END_PHASE_CHOICE.id().equals(p.getPurpose())) {
                    assertThat(p.getEffects()).anyMatch(Prompt.OfferedEffect::delayed);
                    if (asked[0]) return first(p);
                    // The first choice: the delayed one, or the regular ones (with the option to pass)
                    asked[0] = true;
                    assertThat(p.getEffects()).extracting(Prompt.OfferedEffect::effectId).contains(TurnRules.REGULAR_EFFECTS);
                    assertThat(p.getMin()).isZero();
                    return List.of(first);
                }
                return first(p);
            });
            assertThat(asked[0]).as(first).isTrue();
            // Each one was link 1 of its own chain
            assertThat(links()).as(first).containsExactly(1, 1);
            assertThat(activated().get(0)).as(first).isEqualTo(first.equals("regular") ? "Fogler" : "Segador De Almas");
            assertThat(fogler.isTapped()).isFalse();
            assertThat(host.getTributeZone()).contains(segador);
            assertThat(room.getCurrentTurnUserId()).isEqualTo("guest");
        }
    }

    @Test
    void aDelayedEffectIsAppliedOnceBothPlayersPass() {
        onField(host, card("gm", "Guardia Del Muro", 2, 2, "W")).setTapped(true);
        onField(host, card("ally", "Aliado", 1, 1, "W"), BACK);
        CardSlot segador = onField(host, card("seg", "Segador De Almas", 1, 1, "P"));
        delayed("host", "seg");
        assertThat(act("host", "ENTER_END_PHASE").getError()).isNull();
        int[] forced = {0};
        play(p -> {
            if (PromptPurpose.END_PHASE_CHOICE.id().equals(p.getPurpose())) {
                if (p.getMin() == 0) return List.of();
                forced[0]++;
                return first(p);
            }
            return PromptPurpose.OPTIONAL.id().equals(p.getPurpose()) ? List.of() : first(p);
        });
        // The host passed, the regular effects were chained (Guardia declined), and then the delayed one could not wait
        assertThat(forced[0]).isEqualTo(1);
        assertThat(activated()).containsExactly("Segador De Almas");
        assertThat(host.getTributeZone()).contains(segador);
        assertThat(room.getCurrentTurnUserId()).isEqualTo("guest");
    }

    @Test
    void albionAndLittleKnightTheOptionalEffectBeforeOrAfterTheRivalsDelayedOne() {
        // The FAQ of the OCG (2024-08-29): the turn player may activate their optional effect first, or pass; the rival's
        // delayed return happens; the optional one can still be activated after. Here: Guardia Del Muro and a Segador's
        // "tribútala al final del turno" of the rival
        for (boolean guardiaFirst : new boolean[] {true, false}) {
            setUp();
            onField(host, card("gm", "Guardia Del Muro", 2, 2, "W")).setTapped(true);
            onField(host, card("ally", "Aliado", 1, 1, "W"), BACK);
            CardSlot segador = onField(guest, card("seg", "Segador De Almas", 1, 1, "P"));
            delayed("guest", "seg");
            assertThat(act("host", "ENTER_END_PHASE").getError()).isNull();
            boolean[] declined = {false};
            play(p -> {
                if (PromptPurpose.OPTIONAL.id().equals(p.getPurpose()) && !guardiaFirst && !declined[0]) {
                    declined[0] = true;
                    return List.of();
                }
                return first(p);
            });
            assertThat(activated()).as("guardia first: " + guardiaFirst)
                    .containsExactly(guardiaFirst ? List.of("Guardia Del Muro", "Segador De Almas").toArray(new String[0])
                            : List.of("Segador De Almas", "Guardia Del Muro").toArray(new String[0]));
            assertThat(guest.getTributeZone()).contains(segador);
            assertThat(room.getCurrentTurnUserId()).isEqualTo("guest");
        }
    }

    @Test
    void twoAntorchasSummonOnlyOneLegionarioATurn() {
        // Designer, 2026-11-29: Antorcha Legionaria is "(1)", once per turn between copies (by name)
        onField(host, legionario(card("ant1", "Antorcha Legionaria", 2, 2, "R")));
        onField(host, legionario(card("ant2", "Antorcha Legionaria", 2, 2, "R")));
        onField(host, legionario(card("peon", "Peón De Los Leones Dorados", 1, 1, "R")), BACK);
        CardSlot l1 = legionario(card("lh1", "Legionario Uno", 2, 2, "R"));
        CardSlot l2 = legionario(card("lh2", "Legionario Dos", 2, 2, "R"));
        host.getHand().add(l1);
        host.getHand().add(l2);
        int[] offeredBoth = {0};
        assertThat(act("host", "ENTER_END_PHASE").getError()).isNull();
        play(p -> {
            if (PromptPurpose.OPTIONAL.id().equals(p.getPurpose()) && p.getValidIds().containsAll(List.of("ant1", "ant2"))) offeredBoth[0]++;
            return first(p);
        });
        // Both triggered, one was used: the other one cannot be activated any more this turn
        assertThat(offeredBoth[0]).isEqualTo(1);
        assertThat(activated()).containsExactly("Antorcha Legionaria");
        assertThat(List.of(l1, l2)).filteredOn(c -> host.getField().contains(c)).hasSize(1);
        assertThat(room.getCurrentTurnUserId()).isEqualTo("guest");
    }

    private static CardSlot legionario(CardSlot c) {
        c.setClasses(new ArrayList<>(List.of("legionario")));
        return c;
    }

    // ------------------------------------------------------------------ helpers

    /** Answers every prompt with `chooser` (the move up and the priority are always passed). */
    private void play(Function<Prompt, List<String>> chooser) {
        for (int i = 0; i < 80 && room.getPrompt() != null; i++) {
            Prompt p = room.getPrompt();
            List<String> picks = PromptPurpose.ADVANCE.id().equals(p.getPurpose()) || PromptPurpose.PRIORITY.id().equals(p.getPurpose())
                    ? List.of() : chooser.apply(p);
            GameAction action = new GameAction();
            action.setType("RESOLVE_PROMPT");
            Map<String, Object> payload = new HashMap<>();
            payload.put("promptId", p.getId());
            payload.put("chosen", new ArrayList<>(picks));
            payload.put("order", new ArrayList<>());
            action.setPayload(payload);
            GameStateUpdate update = service.applyAction(room.getRoomId(), p.getPlayerId(), action);
            assertThat(update.getError()).as(p.getTitle()).isNull();
        }
        assertThat(room.getPrompt()).isNull();
    }

    /** As many of the first valid cards as the prompt needs (at least one). */
    private static List<String> first(Prompt p) {
        int n = Math.min(p.getValidIds().size(), Math.max(1, p.getMin()));
        List<String> picks = new ArrayList<>();
        for (int i = 0; i < n; i++) picks.add(p.getValidIds().get(i));
        return picks;
    }

    private GameStateUpdate act(String userId, String type) {
        GameAction action = new GameAction();
        action.setType(type);
        action.setPayload(new HashMap<>(Map.of()));
        return service.applyAction(room.getRoomId(), userId, action);
    }

    /** The effects chained, in order, by the name of their card. */
    private List<String> activated() {
        List<String> names = new ArrayList<>();
        for (GameEvent e : room.getTimeline()) {
            if (GameEvent.EFFECT_ACTIVATED.equals(e.getType())) names.add(String.valueOf(e.getData().get("sourceName")));
        }
        return names;
    }

    /** The rest of an effect of `who`'s card `id` left for the end of the turn ("tribútala al final del turno"). */
    private void delayed(String who, String id) {
        room.getUsedThisTurn().add(StepHelpers.DELAYED + who + "|" + id + "|segador-de-almas:final-del-turno|" + id);
    }

    private List<Object> links() {
        return room.getTimeline().stream().filter(e -> GameEvent.EFFECT_ACTIVATED.equals(e.getType()))
                .map(e -> e.getData().get("link")).toList();
    }

    private long turnEnds() {
        return room.getTimeline().stream().filter(e -> GameEvent.TURN_END.equals(e.getType())).count();
    }

    private long attacks() {
        return room.getTimeline().stream().filter(e -> GameEvent.ATTACK_DECLARED.equals(e.getType())).count();
    }
}
