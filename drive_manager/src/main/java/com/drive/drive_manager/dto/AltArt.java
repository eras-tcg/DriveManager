package com.drive.drive_manager.dto;

import lombok.Data;
import lombok.NoArgsConstructor;

/**
 * One alternative art of a card (Card.altArts): a very rare picture of the same card a pulled copy may come out with.
 * `name` is what it is called on the site, as a custom rarity ("Secreta", "Halloween"…; null: "Alternativo N");
 * `odds` is its own chance per pulled copy; null takes the shop's (ShopOdds.alt).
 */
@Data
@NoArgsConstructor
public class AltArt {

    /** Short id, kept in the collection's keys ("alt-" + id + "-" + finish): letters and digits only. */
    private String id;
    /** Its image: the key in R2 (AltArtService), kept as a key and read and written as its public address. */
    private String url;
    private Double odds;
    private String name;

    public AltArt(String id, String url, Double odds) {
        this(id, url, odds, null);
    }

    public AltArt(String id, String url, Double odds, String name) {
        this.id = id;
        this.url = com.drive.drive_manager.service.PublicImages.key(url);
        this.odds = odds;
        this.name = name;
    }

    public String getUrl() {
        return com.drive.drive_manager.service.PublicImages.url(url);
    }

    public void setUrl(String url) {
        this.url = com.drive.drive_manager.service.PublicImages.key(url);
    }

    /** The image as kept: its key in R2 (or an address saved before keys). */
    @com.fasterxml.jackson.annotation.JsonIgnore
    public String getKey() {
        return url;
    }
}
