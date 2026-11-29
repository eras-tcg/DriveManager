package com.drive.drive_manager.service;

import org.bson.Document;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.data.mongodb.core.MongoTemplate;
import org.springframework.data.mongodb.core.query.Query;
import org.springframework.data.mongodb.core.query.Update;

import javax.imageio.ImageIO;
import java.awt.image.BufferedImage;
import java.io.ByteArrayOutputStream;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/** A player's image gets a key of its own version; the one before is deleted. */
class UserImageStoreTest {

    private R2Service r2;
    private MongoTemplate mongo;
    private AvatarService avatars;

    @BeforeEach
    void setUp() {
        r2 = mock(R2Service.class);
        mongo = mock(MongoTemplate.class);
        avatars = new AvatarService(r2, mongo);
        PublicImages.setBase("https://pub.r2.dev");
    }

    @AfterEach
    void tearDown() {
        PublicImages.setBase("");
    }

    @Test
    void anUploadGetsAVersionedKeyAndDropsTheImageOfBeforeKeys() throws Exception {
        when(mongo.findById("u1", Document.class, "user_avatars")).thenReturn(new Document("_id", "u1").append("version", 3L));
        String url = avatars.put("u1", png());
        assertThat(url).matches("https://pub[.]r2[.]dev/avatars/u1/[0-9]+[.]jpg");
        verify(r2).put(eq(url.substring("https://pub.r2.dev/".length())), any(byte[].class), eq("image/jpeg"));
        verify(mongo).upsert(any(Query.class), any(Update.class), eq("user_avatars"));
        verify(r2).delete("avatars/u1.jpg");
    }

    @Test
    void anUploadDropsTheVersionBefore() throws Exception {
        when(mongo.findById("u1", Document.class, "user_avatars")).thenReturn(new Document("_id", "u1").append("key", "avatars/u1/1.jpg"));
        avatars.put("u1", png());
        verify(r2).delete("avatars/u1/1.jpg");
    }

    @Test
    void theAddressIsTheKeysOrTheVersionOfBefore() {
        when(mongo.findById("u1", Document.class, "user_avatars")).thenReturn(new Document("_id", "u1").append("key", "avatars/u1/9.jpg").append("version", 9L));
        when(mongo.findById("u2", Document.class, "user_avatars")).thenReturn(new Document("_id", "u2").append("version", 4L));
        assertThat(avatars.urlOf("u1")).isEqualTo("https://pub.r2.dev/avatars/u1/9.jpg");
        assertThat(avatars.urlOf("u2")).isEqualTo("https://pub.r2.dev/avatars/u2.jpg?v=4");
        assertThat(avatars.urlOf("nobody")).isNull();
    }

    @Test
    void deletingRemovesItsImage() {
        when(mongo.findById("u1", Document.class, "user_avatars")).thenReturn(new Document("_id", "u1").append("key", "avatars/u1/9.jpg"));
        avatars.delete("u1");
        verify(r2).delete("avatars/u1/9.jpg");
        avatars.delete("nobody");
        verify(r2, never()).delete("avatars/nobody.jpg");
    }

    private static byte[] png() throws Exception {
        ByteArrayOutputStream bytes = new ByteArrayOutputStream();
        ImageIO.write(new BufferedImage(40, 40, BufferedImage.TYPE_INT_RGB), "png", bytes);
        return bytes.toByteArray();
    }
}
