package com.drive.drive_manager.service;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

/**
 * Where a public image is read: the bucket's public address ({@code r2.public-url}) plus its key. The data keeps keys
 * ({@code card-render/<id>/<ms>.jpeg}, {@code editions/E1-<ms>.jpeg}…), never addresses: this is the one place that
 * knows the domain, so changing it needs no data migration. Every key is versioned (a new picture is a new key), so
 * its address can be kept for good.
 *
 * <p>The base is static so the documents (Card, EditionMetadata, AltArt) can compose their addresses when they are
 * written as JSON; Spring sets it once at start.
 */
@Component
public class PublicImages {

    /** The editions' API path of before (covers uploaded from a local folder): its file is under editions/ in R2. */
    static final String LEGACY_EDITION_PATH = "/api/drive/editions/image/";

    private static volatile String base = "";

    public PublicImages(@Value("${r2.public-url:}") String publicUrl) {
        setBase(publicUrl);
    }

    /** For tests and the constructor. */
    public static void setBase(String publicUrl) {
        base = publicUrl == null ? "" : publicUrl.strip().replaceAll("/+$", "");
    }

    /**
     * The address of a key. An address (http…, data:, or a path of this server) is answered as it is: data saved before
     * keys, or an image from elsewhere. The editions' old API path becomes its public address.
     */
    public static String url(String keyOrUrl) {
        if (keyOrUrl == null || keyOrUrl.isBlank()) return keyOrUrl;
        if (keyOrUrl.startsWith(LEGACY_EDITION_PATH)) return url("editions/" + keyOrUrl.substring(LEGACY_EDITION_PATH.length()));
        if (isAddress(keyOrUrl)) return keyOrUrl;
        return base.isEmpty() ? keyOrUrl : base + "/" + keyOrUrl;
    }

    /**
     * The key of an address of this bucket (without its ?v=…), or the editions' old API path's key; anything else (a key
     * already, an image from elsewhere) as it is.
     */
    public static String key(String urlOrKey) {
        if (urlOrKey == null || urlOrKey.isBlank()) return urlOrKey;
        if (urlOrKey.startsWith(LEGACY_EDITION_PATH)) return "editions/" + strip(urlOrKey.substring(LEGACY_EDITION_PATH.length()));
        if (!base.isEmpty() && urlOrKey.startsWith(base + "/")) return strip(urlOrKey.substring(base.length() + 1));
        return urlOrKey;
    }

    private static boolean isAddress(String s) {
        return s.startsWith("http://") || s.startsWith("https://") || s.startsWith("data:") || s.startsWith("blob:") || s.startsWith("/");
    }

    private static String strip(String s) {
        int q = s.indexOf('?');
        return q < 0 ? s : s.substring(0, q);
    }
}
