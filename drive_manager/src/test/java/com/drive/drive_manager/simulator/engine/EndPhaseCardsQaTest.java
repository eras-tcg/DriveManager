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
 * QA of the end phase in rounds (designer, 2026-11-29), card by card and in combinations: each end-of-turn effect does what
 * its text says, is mandatory or optional as printed, and is "una vez por turno" per copy (Antorcha Legionaria by name);
 * delayed effects ("al final del turno: …") are applied in the end phase of the turn they were left, in their own chain.
 * Played through the room (ENTER_END_PHASE and RESOLVE_PROMPT), as a player would.
 */
@Tag("engine")
class EndPhaseCardsQaTest {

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
        host.setDeck(deck("hd", 12));
        guest.setDeck(deck("gd", 12));
        for (int i = 1; i <= 8; i++) {
            host.getLifeStack().add(card("hl" + i, "Vida H" + i, 1, 1, "R"));
            guest.getLifeStack().add(card("gl" + i, "Vida G" + i, 1, 1, "R"));
        }
    }

    // ------------------------------------------------------------------ mandatory reactivations

    @Test
    void foglerIsMandatoryAndEachCopyReactivatesItself() {
        CardSlot f1 = tapped(onField(host, card("f1", "Fogler", 1, 1, "G")));
        CardSlot f2 = tapped(onField(host, card("f2", "Fogler", 1, 1, "G")));
        endTurn("host", p -> {
            assertThat(PromptPurpose.OPTIONAL.id()).as("Fogler is mandatory").isNotEqualTo(p.getPurpose());
            return first(p);
        });
        assertThat(activated()).containsExactly("Fogler", "Fogler");
        assertThat(f1.isTapped()).isFalse();
        assertThat(f2.isTapped()).isFalse();
        assertThat(turnEnds()).isEqualTo(2);
        assertThat(room.getCurrentTurnUserId()).isEqualTo("guest");
    }

    @Test
    void foglerDoesNotTriggerInTheRivalsTurn() {
        CardSlot f = tapped(onField(guest, card("f1", "Fogler", 1, 1, "G")));
        endTurn("host", EndPhaseCardsQaTest::first);
        assertThat(activated()).isEmpty();
        // It was untapped by the guest's own turn start, not by its effect
        assertThat(turnEnds()).isEqualTo(1);
        assertThat(f.isTapped()).isFalse();
    }

    @Test
    void twoCaballeriasReactivateUpToSixCards() {
        // Designer, 2026-11-29: "sip, serían 6, no hay problema" (per copy)
        List<CardSlot> all = new ArrayList<>();
        all.add(tapped(onField(host, card("c1", "Caballería Abanderada", 4, 4, "W"))));
        all.add(tapped(onField(host, card("c2", "Caballería Abanderada", 4, 4, "W"))));
        for (int i = 1; i <= 4; i++) all.add(tapped(onField(host, card("a" + i, "Aliado " + i, 1, 1, "W"), BACK)));
        // Each one reactivates itself and 2 allies (not the other Caballería, that reactivates itself)
        endTurn("host", p -> {
            List<String> allies = p.getValidIds().stream().filter(id -> id.startsWith("a")).limit(Math.max(1, p.getMax())).toList();
            return allies.isEmpty() ? first(p) : allies;
        });
        assertThat(activated()).containsExactly("Caballería Abanderada", "Caballería Abanderada");
        assertThat(all).allMatch(c -> !c.isTapped());
        assertThat(turnEnds()).isEqualTo(2);
    }

    @Test
    void caballeriaReactivatesItselfAndAtMostTwoAllies() {
        CardSlot cab = tapped(onField(host, card("c1", "Caballería Abanderada", 4, 4, "W")));
        List<CardSlot> allies = new ArrayList<>();
        for (int i = 1; i <= 3; i++) allies.add(tapped(onField(host, card("a" + i, "Aliado " + i, 1, 1, "W"), BACK)));
        endTurn("host", EndPhaseCardsQaTest::most);
        assertThat(cab.isTapped()).isFalse();
        assertThat(allies).filteredOn(c -> !c.isTapped()).hasSize(2);
    }

    @Test
    void dendrovoraxReactivatesItselfAndOnlyGreenAlliesOfLevelTwoOrLess() {
        CardSlot dendro = tapped(onField(host, card("d", "Dendrovorax", 4, 4, "G")));
        CardSlot g2 = tapped(onField(host, card("g2", "Verde Dos", 2, 2, "G"), BACK));
        CardSlot g3 = tapped(onField(host, card("g3", "Verde Tres", 3, 3, "G"), BACK));
        CardSlot r1 = tapped(onField(host, card("r1", "Rojo Uno", 1, 1, "R"), BACK));
        List<List<String>> offered = new ArrayList<>();
        endTurn("host", p -> {
            offered.add(p.getValidIds());
            return most(p);
        });
        assertThat(activated()).containsExactly("Dendrovorax");
        assertThat(offered).anyMatch(ids -> ids.equals(List.of("g2")));
        assertThat(dendro.isTapped()).isFalse();
        assertThat(g2.isTapped()).isFalse();
        assertThat(g3.isTapped()).isTrue();
        assertThat(r1.isTapped()).isTrue();
    }

    @Test
    void heroeReactivatesAtMostThreePrimeraLineaAllies() {
        onField(host, card("h", "Heroe de Primera Línea", 3, 3, "W"));
        List<CardSlot> line = new ArrayList<>();
        for (int i = 1; i <= 4; i++) line.add(tapped(onField(host, card("p" + i, "Soldado de Primera Línea " + i, 1, 1, "W"))));
        CardSlot other = tapped(onField(host, card("o", "Otro", 1, 1, "W"), BACK));
        endTurn("host", EndPhaseCardsQaTest::most);
        assertThat(activated()).containsExactly("Heroe de Primera Línea");
        assertThat(line).filteredOn(c -> !c.isTapped()).hasSize(3);
        assertThat(other.isTapped()).isTrue();
    }

    @Test
    void serenoFronterizoOnlyInTheFrontLine() {
        onField(host, card("s", "Sereno Fronterizo", 2, 2, "W"));
        List<CardSlot> allies = new ArrayList<>();
        for (int i = 1; i <= 3; i++) allies.add(tapped(onField(host, card("a" + i, "Aliado " + i, 1, 1, "W"), BACK)));
        endTurn("host", EndPhaseCardsQaTest::most);
        assertThat(activated()).containsExactly("Sereno Fronterizo");
        assertThat(allies).filteredOn(c -> !c.isTapped()).hasSize(2);

        setUp();
        onField(host, card("s", "Sereno Fronterizo", 2, 2, "W"), BACK);
        tapped(onField(host, card("a1", "Aliado 1", 1, 1, "W"), BACK));
        endTurn("host", EndPhaseCardsQaTest::most);
        assertThat(activated()).isEmpty();
    }

    // ------------------------------------------------------------------ every turn

    @Test
    void marrowTributesOneFaceUpLifeAtTheEndOfEachTurnOncePerTurn() {
        onField(host, card("m", "Marrow", 3, 3, "P"));
        guest.getLifeStack().get(0).setFaceDown(false);
        guest.getLifeStack().get(1).setFaceDown(false);
        int lives = guest.getLifeStack().size();
        endTurn("host", EndPhaseCardsQaTest::first);
        assertThat(activated()).containsExactly("Marrow");
        assertThat(guest.getLifeStack()).hasSize(lives - 1);
        assertThat(guest.getTributeZone()).extracting(CardSlot::getInstanceId).containsExactly("gl1");
        // Once per turn: round 2 did not tribute the other face-up life
        assertThat(turnEnds()).isEqualTo(2);

        // Marrow in the rival's turn ("Todos Los Turnos")
        room.setCurrentPhase("MAIN");
        endTurn("guest", EndPhaseCardsQaTest::first);
        assertThat(activated()).containsExactly("Marrow", "Marrow");
        assertThat(guest.getLifeStack()).hasSize(lives - 2);
        assertThat(room.getCurrentTurnUserId()).isEqualTo("host");
    }

    @Test
    void marrowInTheRetaguardiaDoesNothing() {
        onField(host, card("m", "Marrow", 3, 3, "P"), BACK);
        guest.getLifeStack().get(0).setFaceDown(false);
        endTurn("host", EndPhaseCardsQaTest::first);
        assertThat(activated()).isEmpty();
    }

    @Test
    void centaurosDestroysItselfThenAnEnemyOfLevelThreeOrLessInBothTurns() {
        CardSlot cen = onField(host, card("cen", "Centauros De La Noche Iluminada", 2, 2, "P"));
        CardSlot enemy = onField(guest, card("e", "Enemigo", 3, 3, "R"));
        endTurn("host", EndPhaseCardsQaTest::first);
        assertThat(activated()).containsExactly("Centauros De La Noche Iluminada");
        assertThat(host.getField()).doesNotContain(cen);
        assertThat(guest.getField()).doesNotContain(enemy);

        // In the rival's turn too
        setUp();
        room.setCurrentTurnUserId("guest");
        CardSlot cen2 = onField(host, card("cen", "Centauros De La Noche Iluminada", 2, 2, "P"));
        CardSlot e2 = onField(guest, card("e", "Enemigo", 3, 3, "R"));
        endTurn("guest", EndPhaseCardsQaTest::first);
        assertThat(host.getField()).doesNotContain(cen2);
        assertThat(guest.getField()).doesNotContain(e2);
    }

    @Test
    void trampaVegetalGoesBackToTheHandOnlyAtTheEndOfTheRivalsTurn() {
        CardSlot tv = onField(guest, utility("tv", "Trampa Vegetal"), BACK);
        CardSlot own = onField(host, utility("tv2", "Trampa Vegetal"), BACK);
        endTurn("host", EndPhaseCardsQaTest::first);
        assertThat(activated()).containsExactly("Trampa Vegetal");
        assertThat(guest.getHand()).contains(tv);
        assertThat(host.getField()).contains(own);
    }

    @Test
    void apostolNeedsTwentyTributesAndWorksInBothTurns() {
        onField(guest, card("apo", "Apostol De La Ruina", 4, 4, "P"));
        for (int i = 1; i <= 20; i++) guest.getTributeZone().add(card("vt" + i, "Violeta " + i, 1, 1, "P"));
        int lives = host.getLifeStack().size();
        endTurn("host", EndPhaseCardsQaTest::most);
        assertThat(activated()).containsExactly("Apostol De La Ruina");
        assertThat(guest.getTributeZone()).hasSize(10);
        assertThat(guest.getDeck()).hasSize(12 - 1 + 10);
        assertThat(host.getLifeStack().size()).isLessThan(lives);

        // Without 20 tributes it is not offered
        setUp();
        onField(guest, card("apo", "Apostol De La Ruina", 4, 4, "P"));
        for (int i = 1; i <= 19; i++) guest.getTributeZone().add(card("vt" + i, "Violeta " + i, 1, 1, "P"));
        endTurn("host", EndPhaseCardsQaTest::most);
        assertThat(activated()).isEmpty();

        // [espectro] counts too ("Violeta o [espectro]"): 19 Violeta + 1 [espectro] Rojo
        setUp();
        onField(guest, card("apo", "Apostol De La Ruina", 4, 4, "P"));
        for (int i = 1; i <= 19; i++) guest.getTributeZone().add(card("vt" + i, "Violeta " + i, 1, 1, "P"));
        CardSlot esp = card("esp", "Espectro Rojo", 1, 1, "R");
        esp.setClasses(new ArrayList<>(List.of("espectro")));
        guest.getTributeZone().add(esp);
        endTurn("host", EndPhaseCardsQaTest::most);
        assertThat(activated()).containsExactly("Apostol De La Ruina");
    }

    // ------------------------------------------------------------------ optional ones

    @Test
    void guardiaDelMuroIsOptionalAndTributesAnAllyToReactivate() {
        CardSlot gm = tapped(onField(host, card("gm", "Guardia Del Muro", 2, 2, "W")));
        CardSlot ally = onField(host, card("ally", "Aliado", 1, 1, "W"), BACK);
        boolean[] optional = {false};
        endTurn("host", p -> {
            if (PromptPurpose.OPTIONAL.id().equals(p.getPurpose()) && p.getValidIds().contains("gm")) optional[0] = true;
            return first(p);
        });
        assertThat(optional[0]).isTrue();
        assertThat(gm.isTapped()).isFalse();
        assertThat(host.getTributeZone()).contains(ally);
        assertThat(turnEnds()).isEqualTo(2);
    }

    @Test
    void ballestaExhaustedOrInTheRetaguardiaIsNotOffered() {
        tapped(onField(host, card("b1", "Ballesta Montada", 3, 3, "W")));
        onField(host, card("b2", "Ballesta Montada", 3, 3, "W"), BACK);
        endTurn("host", EndPhaseCardsQaTest::first);
        assertThat(activated()).isEmpty();
        assertThat(attacks()).isZero();
    }

    @Test
    void ballestaAttacksWithoutExhaustingItself() {
        CardSlot b = onField(host, card("b1", "Ballesta Montada", 3, 3, "W"));
        int lives = guest.getLifeStack().size();
        endTurn("host", p -> PromptPurpose.OPTIONAL.id().equals(p.getPurpose()) ? first(p) : List.of());
        assertThat(attacks()).isEqualTo(1);
        assertThat(b.isTapped()).isFalse();
        assertThat(guest.getLifeStack().size()).isLessThan(lives);
    }

    @Test
    void anAntorchaSummonedByAnotherAntorchaCannotActivateTheSameTurn() {
        // Designer, 2026-11-29: Antorcha Legionaria is "(1)", by name: a new Antorcha is another card, but the same name
        onField(host, legionario(card("ant1", "Antorcha Legionaria", 2, 2, "R")));
        onField(host, legionario(card("l1", "Legionario Uno", 1, 1, "R")));
        onField(host, legionario(card("l2", "Legionario Dos", 1, 1, "R")), BACK);
        CardSlot ant2 = legionario(card("ant2", "Antorcha Legionaria", 2, 2, "R"));
        host.getHand().add(ant2);
        host.getHand().add(legionario(card("l3", "Legionario Tres", 1, 1, "R")));
        List<String> offeredAntorchas = new ArrayList<>();
        endTurn("host", p -> {
            if (PromptPurpose.OPTIONAL.id().equals(p.getPurpose())) offeredAntorchas.addAll(p.getValidIds());
            // The summon: the other Antorcha, in the Línea frontal when asked
            if (p.getValidIds().contains("ant2")) return List.of("ant2");
            return first(p);
        });
        assertThat(host.getField()).contains(ant2);
        assertThat(activated()).containsExactly("Antorcha Legionaria");
        assertThat(offeredAntorchas).doesNotContain("ant2");
        assertThat(host.getHand()).extracting(CardSlot::getInstanceId).contains("l3");
    }

    @Test
    void twoPuertosDeCineriaGiveTwoGems() {
        // Designer, 2026-11-29: per copy, "cada uno te deja hacer un cambio de un artefacto por una gema"
        room.setSharedCounter(2); // the host (first player) has -2 gems
        onField(host, structure("pc1", "Puerto de Cineria"), BACK);
        onField(host, structure("pc2", "Puerto de Cineria"), BACK);
        CardSlot a1 = onField(host, artefacto("ar1"), BACK);
        CardSlot a2 = onField(host, artefacto("ar2"), BACK);
        CardSlot a3 = onField(host, artefacto("ar3"), BACK);
        endTurn("host", EndPhaseCardsQaTest::first);
        assertThat(activated()).containsExactly("Puerto de Cineria", "Puerto de Cineria");
        assertThat(List.of(a1, a2, a3)).filteredOn(c -> host.getTributeZone().contains(c)).hasSize(2);
        // Two gems, one per copy (the turn start of the rival moves the Contador after it: counted on the history)
        assertThat(room.getEventLog()).filteredOn(e -> "GAIN_GEMS".equals(e.getKind())).hasSize(2);
    }

    @Test
    void twoPuertosWithMinusOneGemTheSecondFindsZeroGemsAndDoesNothing() {
        // Designer, 2026-11-29: "si tienes menos de 0 gemas" is checked again as the effect resolves
        room.setSharedCounter(1); // the host (first player) has -1 gem
        onField(host, structure("pc1", "Puerto de Cineria"), BACK);
        onField(host, structure("pc2", "Puerto de Cineria"), BACK);
        CardSlot a1 = onField(host, artefacto("ar1"), BACK);
        CardSlot a2 = onField(host, artefacto("ar2"), BACK);
        endTurn("host", EndPhaseCardsQaTest::first);
        assertThat(activated()).containsExactly("Puerto de Cineria", "Puerto de Cineria");
        assertThat(room.getEventLog()).filteredOn(e -> "GAIN_GEMS".equals(e.getKind())).hasSize(1);
        assertThat(List.of(a1, a2)).filteredOn(c -> host.getTributeZone().contains(c)).hasSize(1);
    }

    @Test
    void antorchaChecksItsLegionariosAgainAsItResolves() {
        // Guardia Del Muro (link 2) resolves first and tributes a legionario: Antorcha (link 1) finds 2 and summons nothing
        onField(host, legionario(card("ant1", "Antorcha Legionaria", 2, 2, "R")));
        onField(host, legionario(card("l1", "Legionario Uno", 1, 1, "R")));
        CardSlot l2 = onField(host, legionario(card("l2", "Legionario Dos", 1, 1, "R")), BACK);
        tapped(onField(host, card("gm", "Guardia Del Muro", 2, 2, "W")));
        CardSlot inHand = legionario(card("l3", "Legionario Tres", 1, 1, "R"));
        host.getHand().add(inHand);
        endTurn("host", p -> {
            if (PromptPurpose.OPTIONAL.id().equals(p.getPurpose()) && p.getValidIds().contains("ant1")) return List.of("ant1");
            if (p.getValidIds().contains("l2")) return List.of("l2");
            return first(p);
        });
        assertThat(activated()).containsExactly("Antorcha Legionaria", "Guardia Del Muro");
        assertThat(host.getTributeZone()).contains(l2);
        assertThat(host.getHand()).contains(inHand);
    }

    @Test
    void marrowAndSerenoDestroyedBeforeTheyResolveDoNothing() {
        // The rival's Centauros (link after them) resolves first and destroys the card: "si esta carta está en tu línea frontal"
        for (String which : List.of("Marrow", "Sereno Fronterizo")) {
            setUp();
            CardSlot c = onField(host, card("c", which, 2, 2, "P"));
            guest.getLifeStack().get(0).setFaceDown(false);
            CardSlot ally = tapped(onField(host, card("al", "Aliado", 1, 1, "W"), BACK));
            onField(guest, card("cen", "Centauros De La Noche Iluminada", 2, 2, "P"));
            int lives = guest.getLifeStack().size();
            endTurn("host", p -> p.getValidIds().contains("c") && !PromptPurpose.OPTIONAL.id().equals(p.getPurpose())
                    && p.getPlayerId().equals("guest") ? List.of("c") : most(p));
            assertThat(activated()).as(which).containsExactly(which, "Centauros De La Noche Iluminada");
            assertThat(host.getField()).as(which).doesNotContain(c);
            assertThat(guest.getLifeStack()).as(which).hasSize(lives);
            assertThat(ally.isTapped()).as(which).isTrue();
        }
    }

    @Test
    void puertoDeCineriaIsNotOfferedWithoutNegativeGems() {
        room.setSharedCounter(0);
        onField(host, structure("pc1", "Puerto de Cineria"), BACK);
        onField(host, artefacto("ar1"), BACK);
        endTurn("host", EndPhaseCardsQaTest::first);
        assertThat(activated()).isEmpty();
    }

    @Test
    void uzumeKeepsTheChosenEnemyExhaustedDuringTheRivalsNextTurn() {
        onField(host, card("uz", "Uzume", 4, 4, "G"));
        for (int i = 1; i <= 5; i++) host.getTributeZone().add(card("gt" + i, "Verde " + i, 1, 1, "G"));
        CardSlot enemy = tapped(onField(guest, card("e", "Enemigo", 2, 2, "R")));
        endTurn("host", EndPhaseCardsQaTest::most);
        assertThat(activated()).containsExactly("Uzume");
        assertThat(host.getTributeZone()).isEmpty();
        assertThat(room.getCurrentTurnUserId()).isEqualTo("guest");
        assertThat(enemy.isTapped()).as("not reactivated at the guest's turn start").isTrue();
    }

    @Test
    void urielAndSamaelTogetherEachPlacesItsAngel() {
        CardSlot uriel = onField(host, card("ur", "Uriel el Fuego de la Esperanza", 4, 4, "W"));
        uriel.getMaterials().add(card("um", "Material U", 1, 1, "W"));
        CardSlot samael = onField(host, card("sa", "Samael el Fuego de la Destrucción", 4, 4, "P"));
        samael.getMaterials().add(card("sm", "Material S", 1, 1, "P"));
        CardSlot fallen = withClass(card("fa", "Caído", 3, 3, "P"), "ángel caído");
        CardSlot angel = withClass(card("an", "Ángel", 2, 2, "W"), "ángel");
        host.getTributeZone().add(fallen);
        host.getTributeZone().add(angel);
        endTurn("host", EndPhaseCardsQaTest::first);
        assertThat(activated()).containsExactlyInAnyOrder("Uriel el Fuego de la Esperanza", "Samael el Fuego de la Destrucción");
        assertThat(host.getField()).contains(fallen, angel);
        assertThat(uriel.getMaterials()).isEmpty();
        assertThat(samael.getMaterials()).isEmpty();
        assertThat(turnEnds()).isEqualTo(2);
    }

    @Test
    void reyFrancoPromotesFromTheHandForTwoLessOncePerTurn() {
        onField(host, card("rf", "Rey Franco", 7, 4, "R"));
        CardSlot summoner = onField(host, card("s1", "Invocador", 1, 1, "R"));
        CardSlot promo = card("pr", "Ascenso Rojo", 2, 2, "R");
        promo.setStrength(6);
        promo.setSpecialSummonKind("promotion");
        promo.setSpecialCost(2);
        promo.setRequirement("criatura nivel 1.");
        Req.program(promo);
        host.getHand().add(promo);
        int[] offers = {0};
        endTurn("host", p -> {
            if (PromptPurpose.OPTIONAL.id().equals(p.getPurpose()) && p.getValidIds().contains("rf")) offers[0]++;
            if (p.getValidIds().contains("pr")) return List.of("pr");
            if (p.getValidIds().contains("s1")) return List.of("s1");
            return first(p);
        });
        assertThat(activated()).containsExactly("Rey Franco");
        assertThat(host.getField()).contains(promo).doesNotContain(summoner);
        // Round 2 did not offer it again ("una vez por turno")
        assertThat(offers[0]).isEqualTo(1);
        assertThat(turnEnds()).isEqualTo(2);
    }

    @Test
    void dragonTempladoAsAResourceLetsTheAllyAttackOncePerTurn() {
        CardSlot ally = onField(host, card("al", "Aliado Dragón", 3, 3, "R"));
        ally.getResources().add(card("dt", "Dragón Templado", 3, 3, "R"));
        endTurn("host", p -> PromptPurpose.OPTIONAL.id().equals(p.getPurpose()) ? first(p) : List.of());
        assertThat(activated()).containsExactly("Aliado Dragón");
        assertThat(attacks()).isEqualTo(1);
        assertThat(turnEnds()).isEqualTo(2);
    }

    // ------------------------------------------------------------------ delayed effects

    @Test
    void calaveraErranteDelayedSummonsAnExhaustedCalaveraInTheFrontLine() {
        CardSlot cal = card("cal", "Calavera Errante", 1, 1, "P");
        host.getDiscardPile().add(cal);
        delayed("host", "cal", "calavera-errante:final-del-turno", "");
        endTurn("host", EndPhaseCardsQaTest::first);
        assertThat(delayedActivated()).containsExactly("Calavera Errante");
        assertThat(host.getField()).contains(cal);
        assertThat(cal.isTapped()).isTrue();
        assertThat(cal.getY()).isLessThan(50.0);
    }

    @Test
    void esqueletoDelayedMaySummonAMuertoVivienteExhausted() {
        CardSlot esq = card("esq", "Esqueleto De Las Mazmorras", 2, 2, "P");
        host.getDiscardPile().add(esq);
        CardSlot mv = withClass(card("mv", "Zombi", 2, 2, "P"), "muerto viviente");
        host.getTributeZone().add(mv);
        delayed("host", "esq", "esqueleto-mazmorras:final-del-turno", "");
        endTurn("host", EndPhaseCardsQaTest::first);
        assertThat(delayedActivated()).containsExactly("Esqueleto De Las Mazmorras");
        assertThat(host.getField()).contains(mv);
        assertThat(mv.isTapped()).isTrue();

        // "puedes": the summon inside it can be declined; the delayed effect is still applied (once)
        setUp();
        host.getDiscardPile().add(card("esq", "Esqueleto De Las Mazmorras", 2, 2, "P"));
        CardSlot mv2 = withClass(card("mv", "Zombi", 2, 2, "P"), "muerto viviente");
        host.getTributeZone().add(mv2);
        delayed("host", "esq", "esqueleto-mazmorras:final-del-turno", "");
        endTurn("host", p -> PromptPurpose.END_PHASE_CHOICE.id().equals(p.getPurpose()) ? first(p) : List.of());
        assertThat(delayedActivated()).containsExactly("Esqueleto De Las Mazmorras");
        assertThat(host.getTributeZone()).contains(mv2);
        assertThat(room.getCurrentTurnUserId()).isEqualTo("guest");
    }

    @Test
    void vigilanteDelayedSummonsALevelThreeMuertoViviente() {
        host.getDiscardPile().add(card("vig", "Vigilante Cadavérico", 4, 4, "P"));
        CardSlot l3 = withClass(card("l3", "Zombi Tres", 3, 3, "P"), "muerto viviente");
        CardSlot l2 = withClass(card("l2", "Zombi Dos", 2, 2, "P"), "muerto viviente");
        host.getDiscardPile().add(l3);
        host.getDiscardPile().add(l2);
        List<List<String>> offered = new ArrayList<>();
        delayed("host", "vig", "vigilante-cadaverico:final-del-turno", "");
        endTurn("host", p -> {
            offered.add(p.getValidIds());
            return first(p);
        });
        assertThat(offered).anyMatch(ids -> ids.equals(List.of("l3")));
        assertThat(host.getField()).contains(l3);
        assertThat(host.getField()).doesNotContain(l2);
    }

    @Test
    void campeonDelayedComesBackWithAVioletLevelOneCreature() {
        CardSlot camp = card("camp", "Campeón de los Muertos Vivientes", 3, 3, "P");
        CardSlot v1 = card("v1", "Violeta Uno", 1, 1, "P");
        host.getDiscardPile().add(camp);
        host.getDiscardPile().add(v1);
        delayed("host", "camp", "campeon-de-los-muertos-vivientes:final-del-turno", "");
        endTurn("host", EndPhaseCardsQaTest::first);
        assertThat(host.getField()).contains(camp, v1);
        assertThat(camp.isTapped()).isTrue();
        assertThat(v1.isTapped()).isTrue();
    }

    @Test
    void peleadorDelayedComesBackToTheFrontLine() {
        CardSlot pel = card("pel", "Peleador del Inframundo", 1, 1, "P");
        host.getTributeZone().add(pel);
        delayed("host", "pel", "peleador-del-inframundo:final-del-turno", "");
        endTurn("host", EndPhaseCardsQaTest::first);
        assertThat(host.getField()).contains(pel);
        assertThat(pel.getY()).isLessThan(50.0);
    }

    @Test
    void segadorAndEspantapajarosDelayedAreTributed() {
        CardSlot seg = onField(host, card("seg", "Segador De Almas", 2, 2, "P"));
        CardSlot esp = onField(host, card("esp", "Espantapajaros Carroñero", 1, 1, "P"));
        delayed("host", "seg", "segador-de-almas:final-del-turno", "seg");
        delayed("host", "esp", "espantapajaros-carronero:final-del-turno", "esp");
        endTurn("host", EndPhaseCardsQaTest::first);
        assertThat(host.getTributeZone()).contains(seg, esp);
        assertThat(delayedActivated()).containsExactlyInAnyOrder("Segador De Almas", "Espantapajaros Carroñero");
        // Each in its own chain
        assertThat(links()).containsExactly(1, 1);
    }

    @Test
    void viajeExtensoDelayedLeavesFourCardsInTheHand() {
        CardSlot viaje = utility("vx", "Viaje Extenso");
        host.getDiscardPile().add(viaje);
        for (int i = 1; i <= 7; i++) host.getHand().add(card("h" + i, "Mano " + i, 1, 1, "R"));
        delayed("host", "vx", "viaje-extenso:final-del-turno", "");
        endTurn("host", EndPhaseCardsQaTest::most);
        assertThat(delayedActivated()).containsExactly("Viaje Extenso");
        assertThat(host.getHand()).hasSize(4);
    }

    @Test
    void janneTheCreaturePlacedGoesBackToTheHandInTheSameEndPhase() {
        CardSlot holder = onField(host, card("hold", "Portador", 2, 2, "G"));
        holder.getResources().add(card("jan", "Janne", 2, 2, "G"));
        CardSlot placed = onField(host, card("pl", "Iniciador Verde", 1, 1, "G"), BACK);
        delayed("host", "hold", "janne:hereda-final-del-turno", "pl");
        endTurn("host", EndPhaseCardsQaTest::first);
        assertThat(host.getHand()).contains(placed);
        assertThat(host.getField()).doesNotContain(placed);
        // In the end phase of the same turn: the turn passed after it
        assertThat(room.getCurrentTurnUserId()).isEqualTo("guest");
        assertThat(delayedActivated()).hasSize(1);
    }

    // ------------------------------------------------------------------ combinations

    @Test
    void centaurosDestroysACalaveraAndItsDelayedEffectGoesInTheNextRound() {
        // A delayed effect left during the end phase triggers in the next round (designer, 2026-11-29)
        onField(host, card("cen", "Centauros De La Noche Iluminada", 2, 2, "P"));
        CardSlot cal = onField(guest, card("cal", "Calavera Errante", 1, 1, "P"));
        guest.getHand().add(card("gh", "Mano G", 1, 1, "P"));
        endTurn("host", EndPhaseCardsQaTest::first);
        assertThat(activated()).containsSequence("Centauros De La Noche Iluminada", "Calavera Errante");
        assertThat(delayedActivated()).containsExactly("Calavera Errante");
        assertThat(guest.getField()).contains(cal);
        // Summoned exhausted (the guest's turn start reactivated it afterwards)
        assertThat(room.getEventLog()).anyMatch(e -> e.getText().contains("Calavera Errante") && e.getText().contains("agota"));
        int delayedRound = roundOf(GameEvent.EFFECT_ACTIVATED, true);
        assertThat(delayedRound).isGreaterThanOrEqualTo(2);
        assertThat(room.getCurrentTurnUserId()).isEqualTo("guest");
    }

    @Test
    void mandatoryEffectsOfBothPlayersActivePlayerFirst() {
        CardSlot fog = tapped(onField(host, card("fog", "Fogler", 1, 1, "G")));
        onField(guest, card("m", "Marrow", 3, 3, "P"));
        host.getLifeStack().get(0).setFaceDown(false);
        onField(guest, card("cen", "Centauros De La Noche Iluminada", 2, 2, "P"));
        CardSlot enemy = onField(host, card("e", "Enemigo", 2, 2, "R"));
        // The guest's Centauros destroys the Enemigo (not Fogler)
        endTurn("host", p -> p.getValidIds().contains("e") ? List.of("e") : first(p));
        assertThat(activated().get(0)).isEqualTo("Fogler");
        assertThat(activated()).containsExactlyInAnyOrder("Fogler", "Marrow", "Centauros De La Noche Iluminada");
        assertThat(fog.isTapped()).isFalse();
        assertThat(host.getLifeStack()).hasSize(7);
        assertThat(host.getField()).doesNotContain(enemy);
    }

    @Test
    void aCombatOfAnEndOfTurnEffectWhileADelayedEffectIsPending() {
        // No programmed delayed effect starts a combat (Takeda would); here the regular one does (Ballesta) while a delayed
        // one waits (Segador), in both orders: each goes in its own chain and both happen
        for (String firstPick : List.of("regular", "seg")) {
            setUp();
            onField(host, card("b1", "Ballesta Montada", 3, 3, "W"));
            CardSlot seg = onField(host, card("seg", "Segador De Almas", 2, 2, "P"));
            delayed("host", "seg", "segador-de-almas:final-del-turno", "seg");
            int lives = guest.getLifeStack().size();
            boolean[] asked = {false};
            endTurn("host", p -> {
                if (PromptPurpose.END_PHASE_CHOICE.id().equals(p.getPurpose()) && !asked[0]) {
                    asked[0] = true;
                    return List.of(firstPick.equals("regular") ? TurnRules.REGULAR_EFFECTS : "seg");
                }
                if (PromptPurpose.BLOCK.id().equals(p.getPurpose())) return List.of();
                return first(p);
            });
            assertThat(asked[0]).as(firstPick).isTrue();
            assertThat(attacks()).as(firstPick).isEqualTo(1);
            assertThat(guest.getLifeStack().size()).as(firstPick).isLessThan(lives);
            assertThat(host.getTributeZone()).as(firstPick).contains(seg);
            assertThat(links()).as(firstPick).containsExactly(1, 1);
            assertThat(room.getCurrentTurnUserId()).as(firstPick).isEqualTo("guest");
        }
    }

    @Test
    void janneWithFoglerAndARivalsDelayedEffect() {
        CardSlot fog = tapped(onField(host, card("fog", "Fogler", 1, 1, "G")));
        CardSlot holder = onField(host, card("hold", "Portador", 2, 2, "G"));
        holder.getResources().add(card("jan", "Janne", 2, 2, "G"));
        CardSlot placed = onField(host, card("pl", "Iniciador Verde", 1, 1, "G"), BACK);
        delayed("host", "hold", "janne:hereda-final-del-turno", "pl");
        CardSlot seg = onField(guest, card("seg", "Segador De Almas", 2, 2, "P"));
        delayed("guest", "seg", "segador-de-almas:final-del-turno", "seg");
        endTurn("host", EndPhaseCardsQaTest::first);
        assertThat(fog.isTapped()).isFalse();
        assertThat(host.getHand()).contains(placed);
        assertThat(guest.getTributeZone()).contains(seg);
        assertThat(delayedActivated()).hasSize(2);
        assertThat(links()).containsOnly(1);
        assertThat(room.getCurrentTurnUserId()).isEqualTo("guest");
    }

    @Test
    void aLongGameWithManyEndOfTurnCardsNeverReachesTheSafetyNet() {
        for (PlayerState p : List.of(host, guest)) {
            String s = p.getUserId().substring(0, 1);
            onField(p, card(s + "fog", "Fogler", 1, 1, "G"));
            onField(p, card(s + "cab", "Caballería Abanderada", 4, 4, "W"));
            onField(p, card(s + "den", "Dendrovorax", 4, 4, "G"));
            onField(p, card(s + "ser", "Sereno Fronterizo", 2, 2, "W"));
            onField(p, card(s + "mar", "Marrow", 3, 3, "P"));
            onField(p, card(s + "bal", "Ballesta Montada", 3, 3, "W"));
            onField(p, card(s + "gm", "Guardia Del Muro", 2, 2, "W"));
            onField(p, card(s + "uz", "Uzume", 4, 4, "G"));
            onField(p, utility(s + "tv", "Trampa Vegetal"), BACK);
            onField(p, structure(s + "pc", "Puerto de Cineria"), BACK);
            for (int i = 1; i <= 6; i++) onField(p, card(s + "a" + i, "Aliado " + i, 1, 1, "G"), BACK);
            for (int i = 1; i <= 25; i++) p.getTributeZone().add(card(s + "t" + i, "Tributo " + i, 1, 1, "G"));
            for (int i = 1; i <= 8; i++) p.getLifeStack().add(card(s + "xl" + i, "Vida extra " + i, 1, 1, "R"));
        }
        for (int turn = 0; turn < 8 && room.getStatus() == GameRoom.RoomStatus.IN_PROGRESS; turn++) {
            String who = room.getCurrentTurnUserId();
            room.setCurrentPhase("MAIN");
            long before = turnEnds();
            endTurn(who, p -> PromptPurpose.BLOCK.id().equals(p.getPurpose()) ? List.of() : most(p));
            if (room.getStatus() != GameRoom.RoomStatus.IN_PROGRESS) break;
            assertThat(room.getCurrentTurnUserId()).as("turn " + turn).isNotEqualTo(who);
            assertThat(turnEnds() - before).as("rounds of turn " + turn).isLessThan(TurnRules.MAX_END_PHASE_ROUNDS);
        }
        assertThat(String.valueOf(room.getEventLog())).doesNotContain("vueltas de efectos de fin de turno");
        assertThat(activated()).isNotEmpty();
    }

    // ------------------------------------------------------------------ helpers

    private void endTurn(String who, Function<Prompt, List<String>> chooser) {
        GameAction action = new GameAction();
        action.setType("ENTER_END_PHASE");
        action.setPayload(new HashMap<>(Map.of()));
        assertThat(service.applyAction(room.getRoomId(), who, action).getError()).isNull();
        play(chooser);
    }

    /** Answers every prompt with `chooser` (the move up and the priority are always passed). */
    private void play(Function<Prompt, List<String>> chooser) {
        for (int i = 0; i < 200 && room.getPrompt() != null; i++) {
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
            assertThat(update.getError()).as(p.getTitle() + " " + p.getPurpose() + " " + picks).isNull();
        }
        assertThat(room.getPrompt()).isNull();
    }

    /** As many of the first valid cards as the prompt needs (at least one). */
    private static List<String> first(Prompt p) {
        int n = Math.min(p.getValidIds().size(), Math.max(1, p.getMin()));
        return new ArrayList<>(p.getValidIds().subList(0, n));
    }

    /** As many of the valid cards as the prompt allows. */
    private static List<String> most(Prompt p) {
        int n = Math.min(p.getValidIds().size(), Math.max(1, p.getMax()));
        return new ArrayList<>(p.getValidIds().subList(0, n));
    }

    private static CardSlot tapped(CardSlot c) {
        c.setTapped(true);
        return c;
    }

    private static CardSlot legionario(CardSlot c) {
        return withClass(c, "legionario");
    }

    private static CardSlot withClass(CardSlot c, String cls) {
        c.setClasses(new ArrayList<>(List.of(cls)));
        return c;
    }

    private static CardSlot structure(String id, String name) {
        CardSlot s = utility(id, name);
        s.setCardType("structure");
        return s;
    }

    private static CardSlot artefacto(String id) {
        return withClass(utility(id, "Artefacto " + id), "artefacto");
    }

    /** The rest of an effect of `who`'s card `id` left for the end of the turn (AtEndOfTurn). */
    private void delayed(String who, String id, String script, String subject) {
        room.getUsedThisTurn().add(StepHelpers.DELAYED + who + "|" + id + "|" + script + "|" + subject);
    }

    private List<String> activated() {
        List<String> names = new ArrayList<>();
        for (GameEvent e : room.getTimeline()) {
            if (GameEvent.EFFECT_ACTIVATED.equals(e.getType())) names.add(String.valueOf(e.getData().get("sourceName")));
        }
        return names;
    }

    private List<String> delayedActivated() {
        List<String> names = new ArrayList<>();
        for (GameEvent e : room.getTimeline()) {
            if (GameEvent.EFFECT_ACTIVATED.equals(e.getType()) && Boolean.TRUE.equals(e.getData().get("delayed")))
                names.add(String.valueOf(e.getData().get("sourceName")));
        }
        return names;
    }

    /** The end-phase round the first event of that type (delayed or not) happened in. */
    private int roundOf(String type, boolean delayed) {
        int round = 0;
        for (GameEvent e : room.getTimeline()) {
            if (GameEvent.TURN_END.equals(e.getType())) {
                Object r = e.getData() == null ? null : e.getData().get("round");
                round = r == null ? 1 : ((Number) r).intValue();
            }
            if (type.equals(e.getType()) && delayed == Boolean.TRUE.equals(e.getData().get("delayed"))) return round;
        }
        return -1;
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
