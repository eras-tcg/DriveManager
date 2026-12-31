package com.drive.drive_manager.simulator.catalog;

import com.drive.drive_manager.dto.Card;
import com.drive.drive_manager.repository.CardRepository;
import com.drive.drive_manager.role.ServerRole;
import com.drive.drive_manager.simulator.room.DeckLoader;
import org.bson.Document;
import org.springframework.core.env.Environment;
import org.springframework.data.mongodb.core.MongoTemplate;
import org.springframework.stereotype.Service;

import java.util.ArrayList;
import java.util.Collections;
import java.util.Date;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * The cards the engine does not run in full (metadata id → what is missing), for the catalog's warning. One server looks
 * at its own engine. With the game apart, the engine that counts is the game's, which may be a newer version and may be
 * off: it leaves its answer in the database ({@link #publish}) and the platform reads it. A card made since the game last
 * looked is said not to be programmed when it has effects. A room always checks a deck again with its own engine.
 */
@Service
public class ProgrammedCards {

    static final String COLLECTION = "engine_reports";
    static final String ID = "unprogrammed";
    static final long TTL_MS = 60_000;

    private final DeckLoader decks;
    private final CardRepository cards;
    private final MongoTemplate mongo;
    private final ServerRole role;
    private volatile Map<String, String> kept;
    private volatile long keptAt;
    /** The cards the last answer was about ({@link #changedTo}). */
    private String told;

    public ProgrammedCards(DeckLoader decks, CardRepository cards, MongoTemplate mongo, Environment env) {
        this.decks = decks;
        this.cards = cards;
        this.mongo = mongo;
        this.role = ServerRole.of(env);
    }

    public Map<String, String> unprogrammed() {
        if (role != ServerRole.PLATFORM) return decks.unprogrammedCards();
        Map<String, String> now = kept;
        if (now != null && System.currentTimeMillis() - keptAt < TTL_MS) return now;
        Document report = mongo.findById(ID, Document.class, COLLECTION);
        // The game never ran apart yet: this copy's engine, which is the same image
        if (report == null) return decks.unprogrammedCards();
        now = Collections.unmodifiableMap(read(report, cards.findAll()));
        kept = now;
        keptAt = System.currentTimeMillis();
        return now;
    }

    /** The engine runs those cards now: other than before, the answer is another one, at once. */
    public synchronized void changedTo(String cardsId) {
        if (cardsId.equals(told)) return;
        decks.forgetUnprogrammed();
        if (role == ServerRole.GAME) publish();
        told = cardsId;
    }

    /** The game's answer, kept for when it is off. */
    void publish() {
        List<String> looked = cards.findAll().stream().map(Card::getId).toList();
        List<Document> missing = new ArrayList<>();
        decks.unprogrammedCards().forEach((id, what) -> missing.add(new Document("id", id).append("missing", what)));
        mongo.save(new Document("_id", ID).append("at", new Date()).append("looked", looked).append("cards", missing), COLLECTION);
    }

    static Map<String, String> read(Document report, List<Card> metadata) {
        Map<String, String> missing = new LinkedHashMap<>();
        for (Document d : report.getList("cards", Document.class, List.of())) missing.put(d.getString("id"), d.getString("missing"));
        java.util.Set<String> looked = new java.util.HashSet<>(report.getList("looked", String.class, List.of()));
        Map<String, String> out = new LinkedHashMap<>();
        for (Card card : metadata) {
            String what = looked.contains(card.getId()) ? missing.get(card.getId()) : allMissing(card);
            if (what != null) out.put(card.getId(), what);
        }
        return out;
    }

    /** What the engine says of a card it has no file for (CardEffects.pending), or null when the card has no effects. */
    private static String allMissing(Card card) {
        List<String> parts = new ArrayList<>();
        int own = card.getEffects() == null ? 0 : card.getEffects().size();
        int inherited = card.getInheritEffects() == null ? 0 : card.getInheritEffects().size();
        if (own > 0) parts.add(own + " de " + own + " efectos propios");
        if (inherited > 0) parts.add(inherited + " de " + inherited + " heredados");
        return parts.isEmpty() ? null : String.join("; ", parts);
    }
}
