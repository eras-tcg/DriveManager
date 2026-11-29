package com.drive.drive_manager.simulator.engine;

import com.drive.drive_manager.dto.Card;
import com.drive.drive_manager.simulator.room.*;
import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.DeserializationFeature;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Tag;
import org.springframework.test.util.ReflectionTestUtils;

import java.io.InputStream;
import java.util.*;

import static com.drive.drive_manager.simulator.engine.TestTable.*;
import static org.assertj.core.api.Assertions.assertThat;

/** ST4 (Caballeros) with its real metadata: Ascenso, Enfrentar, Perforante and its effects. */
@Tag("cards")
@Tag("st8")
class St4IntegrationTest {

    private static final double FRONT = 20.0;
    private static final double BACK = 80.0;

    private final ObjectMapper json = new ObjectMapper().configure(DeserializationFeature.FAIL_ON_UNKNOWN_PROPERTIES, false);
    private final RoomService service = new RoomService();
    private Map<String, Card> cards;
    private GameRoom room;
    private PlayerState host;
    private PlayerState guest;
    private int ids;

    @BeforeEach
    void setUp() throws Exception {
        cards = new HashMap<>();
        for (String file : List.of("/simulator/st4-cards.json", "/simulator/st3-cards.json")) {
            try (InputStream in = getClass().getResourceAsStream(file)) {
                List<Card> list = json.readValue(in, new TypeReference<>() {});
                list.forEach(c -> cards.put(c.getCardName(), c));
            }
        }
        room = service.createRoom();
        // These tests chain a lone mandatory effect straight away (its confirmation is tested on its own)
        room.setConfirmMandatory(false);
        host = new PlayerState("host", "Ana");
        guest = new PlayerState("guest", "Beto");
        room.getPlayers().put("host", host);
        room.getPlayers().put("guest", guest);
        room.setStatus(GameRoom.RoomStatus.IN_PROGRESS);
        room.setCurrentTurnUserId("host");
        room.setCurrentPhase("MAIN");
        room.setSharedCounter(-6);
        host.setResourceCount(5);
        guest.setResourceCount(2);
        for (int i = 0; i < 8; i++) {
            host.getDeck().add(slot("Peón De Línea Frontal"));
            guest.getDeck().add(slot("Damon"));
        }
        for (int i = 0; i < 3; i++) {
            CardSlot life = slot("Damon");
            life.setStrength(1);
            guest.getLifeStack().add(life);
        }
    }

    @Test
    void ascensoByTheRulesWithTheRealRequirement() {
        CardSlot ferreo = slot("Caballero Férreo");
        host.getHand().add(ferreo);
        CardSlot peon = onField(host, slot("Peón De Línea Frontal"), FRONT);
        assertThat(SpecialRequirements.canSpecial(room, "host", ferreo)).isFalse();
        onField(host, slot("Espada De Los Leones De Fuego"), BACK);
        assertThat(SpecialRequirements.canSpecial(room, "host", ferreo)).isTrue();
        assertThat(act("host", "RITUAL_SUMMON", Map.of("instanceId", ferreo.getInstanceId(), "summonerId", peon.getInstanceId())).getError()).isNull();
        assertThat(host.getField()).contains(ferreo).doesNotContain(peon);
        assertThat(host.getTributeZone()).contains(peon);
    }

    @Test
    void caballeroUmbrioSummonsARedCreatureToTheFrontLineWhenItAttacks() {
        CardSlot umbrio = onField(host, slot("Caballero Umbrío"), FRONT);
        CardSlot espada = slot("Espada De Los Leones De Fuego");
        host.getHand().add(espada);
        CombatRules.attackByPlayer(room, "host", umbrio.getInstanceId(), null);
        Prompt offer = room.getPrompt();
        assertThat(offer.getPurpose()).isEqualTo("OPTIONAL");
        Answers.answer(room, "host", offer.getId(), List.of(umbrio.getInstanceId()), List.of());
        Prompt pick = room.getPrompt();
        assertThat(pick.getValidIds()).containsExactly(espada.getInstanceId());
        Answers.answer(room, "host", pick.getId(), List.of(espada.getInstanceId()), List.of());
        assertThat(host.getField()).contains(espada);
        assertThat(EffectEngine.inFrontLine(espada)).isTrue();
    }

    @Test
    void caballeroRealGainsStrengthAndPerforanteOnlyIfItSummoned() {
        CardSlot real = onField(host, slot("Caballero Real"), FRONT);
        CardSlot luke = slot("Luke El Filo Rojo");
        host.getHand().add(luke);
        int before = EffectEngine.strength(real);
        CombatRules.attackByPlayer(room, "host", real.getInstanceId(), null);
        Answers.answer(room, "host", room.getPrompt().getId(), List.of(real.getInstanceId()), List.of());
        Answers.answer(room, "host", room.getPrompt().getId(), List.of(luke.getInstanceId()), List.of());
        assertThat(EffectEngine.strength(real)).isEqualTo(before + 3);
        assertThat(real.getTurnKeywords()).contains("Perforante");
        // Luke was summoned by effect: Enfrentar 3 (chained) and its "puedes mover esta carta a tu línea frontal" offered; declined
        assertThat(room.getPrompt().getCardLabels()).containsValue("En Invocación");
        Answers.answer(room, "host", room.getPrompt().getId(), List.of(), List.of());
        assertThat(luke.getTurnKeywords()).contains("Enfrentar 3");
    }

    @Test
    void enfrentarAttacksActiveEnemiesOfThatLevel() {
        CardSlot comandante = onField(host, slot("Comandante De Las Espadas Dragón"), FRONT);
        CardSlot level3 = onField(guest, slot("Zhaglizer"), FRONT);
        CardSlot level4 = onField(guest, slot("Berkelus El Cazarrecompensas Del Bajomundo"), FRONT);
        assertThat(CombatRules.attackByPlayer(room, "host", comandante.getInstanceId(), level4.getInstanceId())).contains("agotadas");
        CardSlot back = onField(guest, slot("Damon"), BACK);
        assertThat(CombatRules.attackByPlayer(room, "host", comandante.getInstanceId(), back.getInstanceId())).contains("retaguardia");
        assertThat(CombatRules.attackByPlayer(room, "host", comandante.getInstanceId(), level3.getInstanceId())).isNull();
        assertThat(room.getTimeline()).extracting(GameEvent::getType).contains(GameEvent.ATTACK_DECLARED);
    }

    @Test
    void perforanteGoesOnToDirectDamageWhenTheBlockerIsDestroyed() {
        CardSlot franchute = onField(host, slot("Franchute"), FRONT);
        onField(guest, slot("Damon"), FRONT);
        CombatRules.attackByPlayer(room, "host", franchute.getInstanceId(), null);
        // The guest blocks with Damon
        Prompt block = room.getPrompt();
        Answers.answer(room, "guest", block.getId(), List.of(block.getValidIds().get(0)), List.of());
        // Damon's "En Destrucción" for the guest: draw 3, tribute 2
        while (room.getPrompt() != null && "guest".equals(room.getPrompt().getPlayerId())) {
            Prompt p = room.getPrompt();
            Answers.answer(room, "guest", p.getId(), p.getValidIds().subList(0, p.getMin()), List.of());
        }
        assertThat(room.getTimeline()).extracting(GameEvent::getType).containsSubsequence(GameEvent.CLASH, GameEvent.LIFE_DAMAGE);
        assertThat(guest.getLifeStack()).hasSize(2);
    }

    @Test
    void reinoMedievalGainsAGemWhenARedAllyIsSummonedByEffect() {
        CardSlot reino = onField(host, slot("Reino Medieval"), BACK);
        CardSlot umbrio = onField(host, slot("Caballero Umbrío"), FRONT);
        host.getHand().add(slot("Espada De Los Leones De Fuego"));
        host.getHand().add(slot("Peón De Línea Frontal"));
        host.getTributeZone().add(slot("Luke El Filo Rojo"));
        int gems = EffectEngine.gemsOf(room, "host");
        CombatRules.attackByPlayer(room, "host", umbrio.getInstanceId(), null);
        Answers.answer(room, "host", room.getPrompt().getId(), List.of(umbrio.getInstanceId()), List.of());
        Prompt pick = room.getPrompt();
        Answers.answer(room, "host", pick.getId(), List.of(pick.getValidIds().get(0)), List.of());
        // Reino Medieval is offered after the summon
        Prompt offer = room.getPrompt();
        assertThat(offer.getValidIds()).contains(reino.getInstanceId());
        Answers.answer(room, "host", offer.getId(), List.of(reino.getInstanceId()), List.of());
        assertThat(reino.isTapped()).isTrue();
        // +1 gem (the summoned creature cost 1: net 0) and Luke back to the hand
        Prompt take = room.getPrompt();
        Answers.answer(room, "host", take.getId(), List.of(take.getValidIds().get(0)), List.of());
        assertThat(host.getHand()).extracting(CardSlot::getCardName).contains("Luke El Filo Rojo");
        assertThat(EffectEngine.gemsOf(room, "host")).isEqualTo(gems);
    }

    @Test
    void espadaDePrimeraLineaGains2OnlyWhileYouControl3RedAllies() {
        CardSlot espada = onField(host, slot("Espada De Primera Línea"), FRONT);
        onField(host, slot("Peón De Línea Frontal"), FRONT);
        EffectEngine.refreshContinuous(room);
        assertThat(EffectEngine.strength(espada)).isEqualTo(3);

        // A third Red ally: the condition holds after that event
        CardSlot peon = slot("Peón De Línea Frontal");
        host.getHand().add(peon);
        assertThat(Summons.normalSummon(room, "host", peon.getInstanceId(), 50.0, 75.0)).isNull();
        while (room.getPrompt() != null) Answers.answer(room, "host", room.getPrompt().getId(), List.of(), List.of());
        assertThat(EffectEngine.strength(espada)).isEqualTo(5);
        assertThat(EffectEngine.keywords(espada)).doesNotContain("Celeridad");

        // One of them leaves: it stops applying right away
        host.getField().remove(peon);
        EffectEngine.refreshContinuous(room);
        assertThat(EffectEngine.strength(espada)).isEqualTo(3);

        // "Turno Aliado": not on the opponent's turn
        host.getField().add(peon);
        room.setCurrentTurnUserId("guest");
        EffectEngine.refreshContinuous(room);
        assertThat(EffectEngine.strength(espada)).isEqualTo(3);
    }

    @Test
    void espadaDePrimeraLineaMayMoveToTheFrontLineWhenSummonedWith3RedAllies() {
        onField(host, slot("Peón De Línea Frontal"), FRONT);
        onField(host, slot("Peón De Línea Frontal"), FRONT);
        CardSlot espada = summonEspada();
        assertThat(EffectEngine.inFrontLine(espada)).isTrue();
    }

    @Test
    void espadaDePrimeraLineaIsNotOfferedTheMoveWithFewerThan3RedAllies() {
        onField(host, slot("Peón De Línea Frontal"), FRONT);
        CardSlot espada = summonEspada();
        assertThat(EffectEngine.inFrontLine(espada)).isFalse();
    }

    /** Summons Espada De Primera Línea to the Retaguardia; accepts what it offers with it, the rest as little as it can. */
    private CardSlot summonEspada() {
        CardSlot espada = slot("Espada De Primera Línea");
        host.getHand().add(espada);
        assertThat(Summons.normalSummon(room, "host", espada.getInstanceId(), 50.0, BACK)).isNull();
        for (int i = 0; i < 20 && room.getPrompt() != null; i++) {
            Prompt p = room.getPrompt();
            String id = espada.getInstanceId();
            boolean move = "OPTIONAL".equals(p.getPurpose()) && p.getValidIds().contains(id);
            List<String> picks = move ? List.of(id) : p.getMin() > 0 ? List.of(p.getValidIds().get(0)) : List.of();
            assertThat(Answers.answer(room, "host", p.getId(), picks, List.of())).isNull();
        }
        return espada;
    }

    @Test
    void franchuteSummonsRedCreaturesOfLevelSum2FromTheHandForFree() {
        CardSlot franchute = slot("Franchute");
        host.getHand().add(franchute);
        CardSlot peon = slot("Peón De Línea Frontal");
        CardSlot umbrio = slot("Caballero Umbrío");
        CardSlot plata = slot("Espada De Plata");
        host.getHand().addAll(List.of(peon, umbrio, plata));
        room.setSharedCounter(-10);
        assertThat(Summons.normalSummon(room, "host", franchute.getInstanceId(), 50.0, 75.0)).isNull();

        Prompt offer = room.getPrompt();
        assertThat(offer.getPurpose()).isEqualTo("OPTIONAL");
        Answers.answer(room, "host", offer.getId(), List.of(franchute.getInstanceId()), List.of());
        Prompt pick = room.getPrompt();
        assertThat(pick.getValidIds()).containsExactlyInAnyOrder(peon.getInstanceId(), umbrio.getInstanceId(), plata.getInstanceId());
        // Levels 1 + 2 go over 2
        assertThat(Answers.answer(room, "host", pick.getId(), List.of(peon.getInstanceId(), plata.getInstanceId()), List.of()))
                .contains("sumar 2");
        int gems = EffectEngine.gemsOf(room, "host");
        assertThat(Answers.answer(room, "host", pick.getId(), List.of(peon.getInstanceId(), umbrio.getInstanceId()), List.of())).isNull();
        assertThat(host.getField()).contains(peon, umbrio);
        assertThat(EffectEngine.gemsOf(room, "host")).isEqualTo(gems);
    }

    @Test
    void franchuteAscendsFromALevel3CreatureWhileTheAlliesAddUpTo5() {
        CardSlot luke = onField(host, slot("Luke El Filo Rojo"), FRONT);
        onField(host, slot("Armadura De Plata"), FRONT);
        CardSlot franchute = slot("Franchute");
        host.getHand().add(franchute);
        room.setSharedCounter(-10);
        assertThat(SpecialRequirements.specialSummonable(room, "host")).contains(franchute.getInstanceId());
        assertThat(SpecialSummons.specialByPlayer(room, "host", franchute.getInstanceId(), luke.getInstanceId())).isNull();
        assertThat(host.getField()).contains(franchute).doesNotContain(luke);
    }

    @Test
    void espadaDePlataDestroyedLetsAnAllyAscendARedCreatureFromTheHandForOneLess() {
        CardSlot plata = onField(host, slot("Espada De Plata"), FRONT);
        CardSlot peon = onField(host, slot("Peón De Línea Frontal"), FRONT);
        onField(host, slot("Espada De Los Leones De Fuego"), BACK);
        CardSlot ferreo = slot("Caballero Férreo");
        host.getHand().add(ferreo);
        int gems = EffectEngine.gemsOf(room, "host");

        assertThat(act("host", "DESTROY_CARD", Map.of("instanceId", plata.getInstanceId())).getError()).isNull();
        // "puedes": it asks first
        Prompt offer = room.getPrompt();
        assertThat(offer.getPurpose()).isEqualTo("OPTIONAL");
        Answers.answer(room, "host", offer.getId(), List.of(plata.getInstanceId()), List.of());
        // A Red creature of the hand, then the summoner that meets its Ascenso (Espada De Plata is no longer on the field)
        Prompt pick = room.getPrompt();
        assertThat(pick.getValidIds()).containsExactly(ferreo.getInstanceId());
        Answers.answer(room, "host", pick.getId(), List.of(ferreo.getInstanceId()), List.of());
        Prompt summoner = room.getPrompt();
        assertThat(summoner.getValidIds()).contains(peon.getInstanceId()).doesNotContain(plata.getInstanceId());
        Answers.answer(room, "host", summoner.getId(), List.of(peon.getInstanceId()), List.of());

        assertThat(host.getField()).contains(ferreo).doesNotContain(peon, plata);
        assertThat(host.getTributeZone()).contains(peon);
        // Its special cost of 1 gem, reduced by 1
        assertThat(EffectEngine.gemsOf(room, "host")).isEqualTo(gems);
    }

    @Test
    void espadaDePlataDoesNothingWithoutARedCreatureInTheHand() {
        CardSlot plata = onField(host, slot("Espada De Plata"), FRONT);
        onField(host, slot("Peón De Línea Frontal"), FRONT);
        assertThat(act("host", "DESTROY_CARD", Map.of("instanceId", plata.getInstanceId())).getError()).isNull();
        assertThat(room.getPrompt()).isNull();
        assertThat(room.getChain()).isEmpty();
    }

    @Test
    void aPlayerWhoCannotDrawAtTheStartOfTheirTurnLoses() {
        guest.getDeck().clear();
        act("host", "ENTER_END_PHASE", Map.of());
        // The end phase may ask for the move up: answer whatever is pending until the turn passes
        for (int i = 0; i < 5 && room.getStatus() == GameRoom.RoomStatus.IN_PROGRESS && "host".equals(room.getCurrentTurnUserId()); i++) {
            if (room.getPrompt() != null) Answers.answer(room, room.getPrompt().getPlayerId(), room.getPrompt().getId(), List.of(), List.of());
            else act("host", "END_TURN", Map.of());
        }
        assertThat(room.getStatus()).isEqualTo(GameRoom.RoomStatus.POST_GAME);
        assertThat(room.getWinnerId()).isEqualTo("host");
        assertThat(room.getEndReason()).isEqualTo("deck");
    }

    // ------------------------------------------------------------------ Helpers

    private GameStateUpdate act(String userId, String type, Map<String, Object> payload) {
        GameAction action = new GameAction();
        action.setType(type);
        action.setPayload(new HashMap<>(payload));
        return service.applyAction(room.getRoomId(), userId, action);
    }

    private CardSlot slot(String name) {
        Card meta = cards.get(name);
        assertThat(meta).as(name).isNotNull();
        CardSlot s = new CardSlot();
        s.setInstanceId("c" + (++ids));
        s.setCardId(meta.getId());
        s.setFaceDown(true);
        com.drive.drive_manager.simulator.room.CardMeta.apply(s, meta.getId(), meta);
        return s;
    }

}
