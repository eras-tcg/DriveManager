package com.drive.drive_manager.dto;

import com.fasterxml.jackson.annotation.JsonCreator;
import lombok.AllArgsConstructor;
import lombok.Data;
import lombok.NoArgsConstructor;
import org.springframework.data.annotation.Id;
import org.springframework.data.mongodb.core.mapping.Document;
import org.springframework.data.mongodb.core.mapping.Field;

import java.util.List;
import java.util.Map;

@Data
@NoArgsConstructor(onConstructor_ = @JsonCreator)
@AllArgsConstructor
@Document(collection = "edition_metadata")
public class EditionMetadata {

    @Id
    private String editionId;

    @Field("edition_name")
    private String editionName;

    @Field("number_of_cards")
    private int numberOfCards;

    @Field("edition_description")
    private String editionDescription;

    /**
     * Its cover: the key in R2 (EditionImageService), or an address from elsewhere. Kept as a key; read and written as
     * its public address (an address of the bucket that comes in is kept as its key).
     */
    @Field("edition_image")
    private String editionImage;

    public String getEditionImage() {
        return com.drive.drive_manager.service.PublicImages.url(editionImage);
    }

    public void setEditionImage(String image) {
        this.editionImage = com.drive.drive_manager.service.PublicImages.key(image);
    }

    /** The cover as kept: its key in R2, or an address from elsewhere. */
    @com.fasterxml.jackson.annotation.JsonIgnore
    public String getEditionImageKey() {
        return editionImage;
    }

    @Field("release_date")
    private String releaseDate;

    /** Its slots: the colors it has and how many cards each (ST2: ["G"] × 18 → G01–G18); null before slots existed. */
    @Field("colors")
    private List<String> colors;

    @Field("cards_per_color")
    private Integer cardsPerColor;

    /** Cards of a color when it has its own count (E1: 25 of each color but 5 white); the rest use cardsPerColor. */
    @Field("cards_by_color")
    private java.util.Map<String, Integer> cardsByColor;

    /** The regulation its cards print (A…): the one a new card of the edition starts with. */
    @Field("regulation")
    private String regulation;

    /** Hidden by an admin (still in development): only admins and testers see it; null or false: visible. */
    @Field("hidden")
    private Boolean hidden;

    /** Whether an admin hid it. */
    @com.fasterxml.jackson.annotation.JsonIgnore
    public boolean isHiddenEdition() {
        return Boolean.TRUE.equals(hidden);
    }

    /** How its cover sits in the card-shaped tiles (the image itself is not cut); null: centered, not zoomed. */
    @Field("cover_frame")
    private CoverFrame coverFrame;

    // ── Booster simulation config ──────────────────────────────────────────────

    @Field("pack_types")
    private List<PackTypeConfig> packTypes;

    @Field("box_config_v2")
    private BoxConfig boxConfig;

    // ── Nested types ───────────────────────────────────────────────────────────

    /** The point of the cover kept in view (x, y in % of the image) and how much it is enlarged (1 = just covers). */
    @Data
    @NoArgsConstructor(onConstructor_ = @JsonCreator)
    @AllArgsConstructor
    public static class CoverFrame {
        private double x;
        private double y;
        private double zoom;
    }

    @Data
    @NoArgsConstructor(onConstructor_ = @JsonCreator)
    @AllArgsConstructor
    public static class PackTypeConfig {
        private String name;

        /** Cards drawn per rarity slot. Keys: "C", "UC", "R", "SR", "SEC" */
        @Field("cards_per_rarity")
        private Map<String, Integer> cardsPerRarity;
    }

    @Data
    @NoArgsConstructor(onConstructor_ = @JsonCreator)
    @AllArgsConstructor
    public static class BoxConfig {
        /** Total number of packs in a box. */
        @Field("total_packs")
        private int totalPacks;

        private List<BoxEntry> entries;
    }

    @Data
    @NoArgsConstructor(onConstructor_ = @JsonCreator)
    @AllArgsConstructor
    public static class BoxEntry {
        @Field("pack_type_name")
        private String packTypeName;

        /**
         * "FIXED"  — always exactly `quantity` packs of this type.
         * "PROB"   — pick a quantity according to `probOptions` distribution.
         * "FLEX"   — fills remaining slots after FIXED and PROB are placed.
         */
        private String mode;

        /** Used when mode = "FIXED". */
        private Integer quantity;

        /** Used when mode = "PROB". Each option: { quantity, prob }; probs must sum to 1. */
        @Field("prob_options")
        private List<ProbOption> probOptions;
    }

    @Data
    @NoArgsConstructor(onConstructor_ = @JsonCreator)
    @AllArgsConstructor
    public static class ProbOption {
        private int quantity;
        private double prob;
    }
}
