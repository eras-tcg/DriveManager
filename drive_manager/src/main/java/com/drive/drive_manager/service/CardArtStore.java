package com.drive.drive_manager.service;

import org.springframework.stereotype.Component;

/**
 * Where the cards' and editions' images are kept: R2, under the key as given ({@code card-art/…}, {@code card-render/…},
 * {@code editions/…}). The public ones are read straight from R2 ({@link PublicImages#url}); only the illustration
 * alone ({@code card-art/}) is served by the cards' API, to whoever manages cards. Local development uses the real
 * bucket too (on purpose: local works on a copy of production).
 */
@Component
public class CardArtStore {

    private final R2Service r2;

    public CardArtStore(R2Service r2) {
        this.r2 = r2;
    }

    public void put(String key, byte[] bytes, String contentType) {
        r2.put(key, bytes, contentType);
    }

    public byte[] get(String key) {
        return r2.get(key);
    }

    public void delete(String key) {
        r2.delete(key);
    }
}
