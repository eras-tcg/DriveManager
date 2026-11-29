package com.drive.drive_manager.service;

import com.drive.drive_manager.dto.DeckList;
import com.drive.drive_manager.dto.DriveCard;
import com.drive.drive_manager.repository.DriveCardRepository;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;

import java.util.Collection;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * A deck's cover is the image address of the card chosen when it was saved: that card's picture may have changed since
 * (redrawn in the editor, its Drive image replaced by the render). Before a deck is answered its cover becomes the
 * card's current image (DriveCard.imageUrl), so every deck shows the card as it is now. An address that is not a card's
 * image is left as it is.
 */
@Service
public class DeckCovers {

    /** The card's metadata id in a render address: the cards' API ({@code /api/cards/<id>/render}) or its key in R2. */
    private static final Pattern RENDER = Pattern.compile("(?:/api/cards/|(?:^|/)card-render/)([A-Za-z0-9_-]+)(?:/|$)");
    /** The image record's id in the address of a Drive file in R2 ({@code …/cards/<id>.jpg}). */
    private static final Pattern DRIVE = Pattern.compile("(?:^|/)cards/([A-Za-z0-9_-]+)\\.jpe?g(?:[?#]|$)");

    private final DriveCardRepository driveCards;
    private final String r2PublicUrl;

    public DeckCovers(DriveCardRepository driveCards, @Value("${r2.public-url:}") String r2PublicUrl) {
        this.driveCards = driveCards;
        this.r2PublicUrl = r2PublicUrl == null ? "" : r2PublicUrl;
    }

    /** The card a cover points to: its image record's id, or its metadata id (a render); null for anything else. */
    record Ref(String driveId, String cardId) {
    }

    static Ref refOf(String cover) {
        if (cover == null || cover.isBlank()) return null;
        Matcher render = RENDER.matcher(cover);
        if (render.find()) return new Ref(null, render.group(1));
        Matcher drive = DRIVE.matcher(cover);
        if (drive.find()) return new Ref(drive.group(1), null);
        return null;
    }

    /** Sets each deck's cover to its card's current image (one look-up for all of them); the same decks, for chaining. */
    public <C extends Collection<DeckList>> C fill(C decks) {
        if (decks == null || decks.isEmpty()) return decks;
        Map<DeckList, Ref> refs = new java.util.IdentityHashMap<>();
        Set<String> ids = new HashSet<>();
        Set<String> cardIds = new HashSet<>();
        for (DeckList deck : decks) {
            if (deck == null) continue;
            Ref ref = refOf(deck.getDeckImage());
            if (ref == null) continue;
            refs.put(deck, ref);
            if (ref.driveId() != null) ids.add(ref.driveId());
            if (ref.cardId() != null) {
                cardIds.add(ref.cardId());
                ids.add(DriveCard.WEB_PREFIX + ref.cardId());
            }
        }
        if (refs.isEmpty()) return decks;
        Map<String, DriveCard> byId = new HashMap<>();
        Map<String, DriveCard> byCard = new HashMap<>();
        for (DriveCard d : driveCards.findAllById(ids)) byId.put(d.getId(), d);
        if (!cardIds.isEmpty()) {
            for (DriveCard d : driveCards.findByRenderOfIn(cardIds)) byCard.putIfAbsent(d.getRenderOf(), d);
        }
        for (Map.Entry<DeckList, Ref> e : refs.entrySet()) {
            Ref ref = e.getValue();
            DriveCard card = ref.driveId() != null ? byId.get(ref.driveId()) : byId.get(DriveCard.WEB_PREFIX + ref.cardId());
            if (card == null && ref.cardId() != null) card = byCard.get(ref.cardId());
            String url = card == null ? null : card.imageUrl(r2PublicUrl);
            if (url != null) e.getKey().setDeckImage(url);
        }
        return decks;
    }

    /** One deck (or null), as {@link #fill}. */
    public DeckList fill(DeckList deck) {
        if (deck != null) fill(List.of(deck));
        return deck;
    }
}
