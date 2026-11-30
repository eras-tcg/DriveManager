package com.drive.drive_manager.dto;

import lombok.AllArgsConstructor;
import lombok.Data;
import lombok.NoArgsConstructor;
import org.springframework.data.annotation.Id;
import org.springframework.data.mongodb.core.mapping.Document;
import org.springframework.data.mongodb.core.mapping.Field;

import java.time.Instant;

@Data
@NoArgsConstructor
@AllArgsConstructor
@Document(collection = "drive_cards")
public class DriveCard {

    @Id
    private String id;

    @Field("file_name")
    private String fileName;

    private String name;

    private Integer number;

    @Field("color_identity")
    private String colorIdentity;

    private String edition;

    @Field("sub_edition")
    private String subEdition;

    @Field("time_stamp")
    private Instant timeStamp;

    /** "web" for a card made in the site's card editor (its image is the editor's finished card); null from Drive. */
    private String source;

    /**
     * The metadata id of the card whose editor render this Drive image shows now: the card was redrawn in the site's editor
     * after its Drive file was uploaded, so the record (and every deck and collection pointing to it) shows the editor's
     * latest image. A new upload from Drive replaces the record and shows the file again. Null: the Drive file.
     */
    @Field("render_of")
    private String renderOf;

    /**
     * The key in R2 of the editor's finished card this record shows (its card's renderKey), set with every render
     * (CardArtService.register). Null: a record from before keys (its address is the cards' API, which redirects).
     */
    @Field("render_key")
    private String renderKey;

    /** The prefix of the image record of a card made in the editor: "web-" + its metadata id. */
    public static final String WEB_PREFIX = "web-";
    public static final String WEB = "web";

    public DriveCard(String id, String fileName, String name, Integer number, String colorIdentity, String edition,
                     String subEdition, Instant timeStamp) {
        this(id, fileName, name, number, colorIdentity, edition, subEdition, timeStamp, null);
    }

    public DriveCard(String id, String fileName, String name, Integer number, String colorIdentity, String edition,
                     String subEdition, Instant timeStamp, String source) {
        this(id, fileName, name, number, colorIdentity, edition, subEdition, timeStamp, source, null, null);
    }

    /** Made in the site's card editor, not synced from Drive. */
    public boolean fromWeb() {
        return WEB.equals(source);
    }

    /**
     * Its image's public address: the editor's finished card, straight from R2 by its versioned key. A record saved
     * before it carried the key goes to the cards' API (which redirects to the same address); one from Drive never
     * redrawn, to its Drive file in R2 (versioned by upload time).
     */
    public String imageUrl(String r2PublicUrl) {
        if (renderKey != null && !renderKey.isBlank()) return base(r2PublicUrl) + "/" + renderKey;
        if (fromWeb() || renderOf != null) {
            String url = "/api/cards/" + renderCardId() + "/render";
            return timeStamp == null ? url : url + "?v=" + timeStamp.toEpochMilli();
        }
        String url = base(r2PublicUrl) + "/cards/" + id + ".jpg";
        return timeStamp == null ? url : url + "?v=" + timeStamp.getEpochSecond();
    }

    /** The key in R2 of the picture it shows (to read it, as the proxy sheet does): its render, or its Drive file. */
    public String imageKey() {
        if (renderKey != null && !renderKey.isBlank()) return renderKey;
        return fromWeb() ? null : "cards/" + id + ".jpg";
    }

    /** The metadata id of the card whose render it shows, or null (a Drive file never redrawn). */
    public String renderCardId() {
        return fromWeb() ? id.substring(WEB_PREFIX.length()) : renderOf;
    }

    private static String base(String r2PublicUrl) {
        return r2PublicUrl == null ? "" : r2PublicUrl.strip().replaceAll("/+$", "");
    }
}
