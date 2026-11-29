package com.drive.drive_manager.controller;

import com.drive.drive_manager.dto.DeckBox;
import com.drive.drive_manager.dto.DeckList;
import com.drive.drive_manager.repository.DeckBoxRepository;
import com.drive.drive_manager.repository.DeckListRepository;
import com.drive.drive_manager.service.ActivityLogService;
import com.drive.drive_manager.service.ProgressionRules;
import com.drive.drive_manager.service.ProgressionService;
import com.drive.drive_manager.service.TestCards;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.authentication.AnonymousAuthenticationToken;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.*;

import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.Optional;

/**
 * GET    /api/drive/decklists          — public decks; with ?userId=, that user's decks (private ones only for the owner)
 * GET    /api/drive/decklists/{id}     — get one (private decks only for the owner)
 * POST   /api/drive/decklists          — create (requires manage_decks)
 * PUT    /api/drive/decklists/{id}     — update (requires manage_decks + ownership; a system deck: simulator_admin)
 * DELETE /api/drive/decklists/{id}     — delete (requires manage_decks + ownership)
 */
@RestController
@RequestMapping("/api/drive/decklists")
public class DeckListController {

    private final DeckListRepository repo;
    private final ProgressionService progression;
    private final ActivityLogService activity;
    private final DeckBoxRepository deckBoxes;
    private final TestCards testCards;

    /** Editions an admin hid: decks with their cards only for admins and testers (and their owner). */
    @org.springframework.beans.factory.annotation.Autowired(required = false)
    private com.drive.drive_manager.service.HiddenEditions hiddenEditions = com.drive.drive_manager.service.HiddenEditions.none();

    /** Longest deck name accepted on create, or on an edit that changes the name (older, longer names are kept). */
    public static final int MAX_NAME_LENGTH = 30;

    /** Each deck answered shows its cover card's current image (absent in unit tests: covers as saved). */
    @org.springframework.beans.factory.annotation.Autowired(required = false)
    private com.drive.drive_manager.service.DeckCovers covers;

    @SuppressWarnings("unchecked")
    private <T> T covered(T decks) {
        if (covers == null) return decks;
        if (decks instanceof DeckList d) covers.fill(d);
        else if (decks instanceof java.util.Collection<?> c) covers.fill((java.util.Collection<DeckList>) c);
        return decks;
    }

    public DeckListController(DeckListRepository repo, ProgressionService progression, ActivityLogService activity,
                              DeckBoxRepository deckBoxes, TestCards testCards) {
        this.repo = repo;
        this.progression = progression;
        this.activity = activity;
        this.deckBoxes = deckBoxes;
        this.testCards = testCards;
    }

    @GetMapping
    public ResponseEntity<List<DeckList>> listAll(
            @RequestParam(required = false) String userId,
            @RequestParam(required = false) boolean publicDecks,
            Authentication auth) {

        if (!publicDecks && userId != null && !userId.isBlank()) {
            List<DeckList> decks = repo.findByUserId(userId);
            if (userId.equals(callerId(auth))) {
                return ResponseEntity.ok(covered(decks));
            }
            return ResponseEntity.ok(covered(decks.stream().filter(deck -> !deck.isPrivateDeck() && !hidden(deck.getCards(), auth)).toList()));
        }
        // A deck with cards in testing is shown only to who may see them
        return ResponseEntity.ok(covered(repo.findPublicDecks().stream().filter(deck -> !hidden(deck.getCards(), auth)).toList()));
    }

    @GetMapping("/{id}")
    public ResponseEntity<DeckList> getOne(@PathVariable String id, Authentication auth) {
        // A private deck is invisible (404) to anyone but its owner
        return repo.findById(id)
                .filter(deck -> !deck.isPrivateDeck() || deck.getUserId() != null && deck.getUserId().equals(callerId(auth)))
                .filter(deck -> deck.getUserId() != null && deck.getUserId().equals(callerId(auth)) || !hidden(deck.getCards(), auth))
                .map(this::covered)
                .map(ResponseEntity::ok)
                .orElse(ResponseEntity.notFound().build());
    }

    @PreAuthorize("hasAuthority('manage_decks')")
    @PostMapping
    public ResponseEntity<Object> create(@RequestBody DeckList body, Authentication auth) {
        String err = validate(body, null, auth);
        if (err != null) return ResponseEntity.badRequest().body(Map.of("error", err));

        String callerId = auth.getName();
        if (body.getUserId() == null || body.getUserId().isBlank()) {
            body.setUserId(callerId);
        } else if (!body.getUserId().equals(callerId)) {
            return ResponseEntity.status(403).body(Map.of("error", "Cannot create a deck for another user"));
        }

        body.setId(null);
        // Only the system makes system decks (SystemDecks) or gives decks to the bot
        body.setSystemDeck(false);
        body.setSystemEdition(null);
        body.setSystemOrder(null);
        body.setBotDeck(false);
        if (body.getCreatedAt() == null) body.setCreatedAt(Instant.now());
        DeckList saved = repo.save(body);
        // A new deck (not an edit) counts for the "Arma tu mazo" step
        progression.record(callerId, ProgressionRules.DECK_SAVED, 1);
        activity.record(callerId, ActivityLogService.DECK_CREATE, deckDetail(saved));
        return ResponseEntity.ok(covered(saved));
    }

    @PreAuthorize("hasAuthority('manage_decks')")
    @PutMapping("/{id}")
    public ResponseEntity<Object> update(@PathVariable String id,
                                         @RequestBody DeckList body,
                                         Authentication auth) {
        Optional<DeckList> existing = repo.findById(id);
        if (existing.isEmpty()) return ResponseEntity.notFound().build();

        String callerId = auth.getName();
        boolean system = existing.get().isSystemDeck();
        if (system ? !hasAuthority(auth, "simulator_admin") : !callerId.equals(existing.get().getUserId())) {
            return ResponseEntity.status(403).body(Map.of("error", system ? "Solo un administrador del simulador edita los mazos del sistema" : "Cannot edit another user's deck"));
        }

        String err = validate(body, existing.get().getDeckName(), auth);
        if (err != null) return ResponseEntity.badRequest().body(Map.of("error", err));

        body.setId(id);
        body.setUserId(existing.get().getUserId());
        if (system) {
            // Edited by an administrator, still the system's: public, author ERAS
            body.setUsername(existing.get().getUsername());
            body.setPrivateDeck(false);
            body.setCreatedAt(existing.get().getCreatedAt());
        }
        // Only a simulator administrator sets it aside for the bot (PUT /{id}/bot-deck): editing the deck keeps it
        body.setBotDeck(existing.get().isBotDeck());
        body.setSystemDeck(existing.get().isSystemDeck());
        body.setSystemEdition(existing.get().getSystemEdition());
        body.setSystemOrder(existing.get().getSystemOrder());
        DeckList saved = repo.save(body);
        activity.record(callerId, ActivityLogService.DECK_UPDATE, deckDetail(saved));
        return ResponseEntity.ok(covered(saved));
    }

    /** A simulator administrator sets a deck aside for the bot to play in ranked Modo solo ({"botDeck": true}), or not. */
    @PreAuthorize("hasAuthority('simulator_admin')")
    @PutMapping("/{id}/bot-deck")
    public ResponseEntity<Object> botDeck(@PathVariable String id, @RequestBody Map<String, Object> body) {
        Optional<DeckList> existing = repo.findById(id);
        if (existing.isEmpty()) return ResponseEntity.notFound().build();
        DeckList deck = existing.get();
        if (!deck.isSystemDeck()) return ResponseEntity.badRequest().body(Map.of("error", "El bot solo juega mazos del sistema"));
        deck.setBotDeck(Boolean.TRUE.equals(body.get("botDeck")));
        return ResponseEntity.ok(covered(repo.save(deck)));
    }

    @PreAuthorize("hasAuthority('manage_decks')")
    @DeleteMapping("/{id}")
    public ResponseEntity<Object> delete(@PathVariable String id, Authentication auth) {
        Optional<DeckList> existing = repo.findById(id);
        if (existing.isEmpty()) return ResponseEntity.notFound().build();

        String callerId = auth.getName();
        if (!callerId.equals(existing.get().getUserId())) {
            return ResponseEntity.status(403).body(Map.of("error", "Cannot delete another user's deck"));
        }

        repo.deleteById(id);
        // The deck leaves every deckbox that held it
        List<DeckBox> holders = deckBoxes.findByDeckIds(id);
        holders.forEach(box -> box.getDeckIds().removeIf(id::equals));
        if (!holders.isEmpty()) deckBoxes.saveAll(holders);
        activity.record(callerId, ActivityLogService.DECK_DELETE, deckDetail(existing.get()));
        return ResponseEntity.noContent().build();
    }

    /** What the activity log keeps of a deck: its id and name. */
    private static Map<String, Object> deckDetail(DeckList deck) {
        Map<String, Object> detail = new java.util.LinkedHashMap<>();
        detail.put("deckId", deck.getId());
        if (deck.getDeckName() != null) detail.put("deckName", deck.getDeckName());
        return detail;
    }

    private static boolean hasAuthority(Authentication auth, String authority) {
        return auth != null && auth.getAuthorities().stream().anyMatch(a -> authority.equals(a.getAuthority()));
    }

    /** Whether a deck with these cards is hidden from the player (cards in testing or of a hidden edition). */
    private boolean hidden(java.util.List<String> cards, Authentication auth) {
        return testCards.hiddenDeck(cards, auth) || hiddenEditions.hiddenDeck(cards, auth);
    }

    /** User id from the JWT, or null for anonymous requests. */
    private static String callerId(Authentication auth) {
        if (auth == null || !auth.isAuthenticated() || auth instanceof AnonymousAuthenticationToken) return null;
        return auth.getName();
    }

    private String validate(DeckList body, String previousName, Authentication auth) {
        if (body.getCards() == null || body.getCards().isEmpty()) {
            return "cards list must not be empty";
        }
        if (testCards.hiddenDeck(body.getCards(), auth)) {
            return "El mazo tiene cartas en prueba que no puedes usar";
        }
        if (hiddenEditions.hiddenDeck(body.getCards(), auth)) {
            return "El mazo tiene cartas de una edición en desarrollo que no puedes usar";
        }
        String name = body.getDeckName();
        if (name != null && name.length() > MAX_NAME_LENGTH && !name.equals(previousName)) {
            return "El nombre del mazo admite hasta " + MAX_NAME_LENGTH + " caracteres";
        }
        // deckImage is now a URL — no card-code membership check needed
        return null;
    }
}
