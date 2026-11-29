package com.drive.drive_manager.dto;

import com.drive.drive_manager.service.PublicImages;
import com.fasterxml.jackson.annotation.JsonIgnore;
import com.fasterxml.jackson.annotation.JsonProperty;
import lombok.AllArgsConstructor;
import lombok.Data;
import lombok.NoArgsConstructor;
import org.springframework.data.annotation.Id;
import org.springframework.data.mongodb.core.mapping.Document;

import java.util.List;
import java.util.Map;

/**
 * Card entity for MongoDB collection 'cards'.
 * Represents a trading card with metadata and effects.
 */
@Data
@NoArgsConstructor
@AllArgsConstructor
@Document(collection = "cards")
public class Card {

    @Id
    private String id;

    private String cardName;
    private String cardType;
    private Integer strength;
    private Integer cost;
    private Integer level;
    private Boolean starter;
    private List<String> cardClasses;
    private String edition;
    private String subEdition;
    private String colorIdentity;
    private Integer cardNumber;
    private String regulation;
    private List<Effect> effects;
    private List<Effect> inheritEffects;
    private List<CardKeywordEffect> keywordEffects;
    private List<CardKeywordEffect> inheritKeywordEffects;
    private Integer specialCost;
    private String specialSummonKind;
    private String requirement;
    private String rarity;
    private List<String> colors;
    /** Enlace: the arrows printed on it ("left", "right"); null or empty for a card without them. */
    private List<String> arrows;
    /** "Criatura Enlace": a creature of that category (its cardType stays "creature"). */
    private Boolean enlace;
    /** Enlace: its link effect ("Efecto de enlace"), what it gives the members of its formation it points to. */
    private List<Effect> formationEffects;
    /** Enlace: the abilities its link effect gives ("Perforante"). */
    private List<CardKeywordEffect> formationKeywordEffects;
    /**
     * How the card editor draws it: frame (standard, semi or full art), gold border, inherit frame, cost/strength left
     * out and the art's framing; kept as the editor sends it. Null for cards made before the editor.
     */
    private Map<String, Object> design;
    /** Its illustration alone (CardArtService): the CardArtStore key and media type; null without one. */
    private String artKey;
    private String artType;
    /** The finished card drawn by the editor from this document and its art (a cache, made again on every save). */
    private String renderKey;
    /**
     * Where the card shines, drawn by the editor with its render (a cache): a PNG twice the card's height, the glossy
     * parts (white) on top and the gold border below, used as masks for the shine laid over the card's image.
     */
    private String shineKey;
    /**
     * Its creature cut out of the illustration (a PNG with transparency, CardArtService): drawn big over its own stage
     * when it is summoned (a full-art card). Null without one.
     */
    private String creatureKey;
    /** In a structure deck (ST…): how many copies of this card the deck brings; null where it does not apply. */
    private Integer deckCopies;
    /**
     * The card's alternative arts, empty for most cards: a copy pulled from a pack may come out with one of them (each
     * by its own odds or the shop's, ShopOdds.alt). Only pictures of the same card, never cards of their own: they
     * have no image record (drive_cards), so no list, search or pack sees them as other cards.
     */
    private List<AltArt> altArts;
    /**
     * Before a card could have several: its only alternative art. Read as the art LEGACY_ART_ID (the copies pulled
     * with it are kept as "alt-" + finish) and dropped the next time the arts change.
     */
    @JsonIgnore
    private String altImage;

    /** The id the single alternative art of before (altImage) goes by. */
    public static final String LEGACY_ART_ID = "0";

    /** The alternative arts, the one of before (altImage) included while it is kept that way. */
    public List<AltArt> getAltArts() {
        if (altArts != null && !altArts.isEmpty()) return altArts;
        if (altImage != null && !altImage.isBlank()) return List.of(new AltArt(LEGACY_ART_ID, altImage, null, null));
        return List.of();
    }

    /** The finished card's public address (straight from R2, versioned by its key); null without a render. */
    @JsonProperty(value = "renderUrl", access = JsonProperty.Access.READ_ONLY)
    public String getRenderUrl() {
        return PublicImages.url(renderKey);
    }

    /** Where the card shines, its public address; null without one. */
    @JsonProperty(value = "shineUrl", access = JsonProperty.Access.READ_ONLY)
    public String getShineUrl() {
        return PublicImages.url(shineKey);
    }

    /** Its creature's cut-out, its public address; null without one. */
    @JsonProperty(value = "creatureUrl", access = JsonProperty.Access.READ_ONLY)
    public String getCreatureUrl() {
        return PublicImages.url(creatureKey);
    }
}
