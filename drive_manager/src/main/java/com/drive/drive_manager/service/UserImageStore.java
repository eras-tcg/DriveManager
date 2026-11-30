package com.drive.drive_manager.service;

import org.bson.Document;
import org.bson.types.ObjectId;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.data.mongodb.core.MongoTemplate;
import org.springframework.data.mongodb.core.query.Criteria;
import org.springframework.data.mongodb.core.query.Query;
import org.springframework.data.mongodb.core.query.Update;
import org.springframework.scheduling.annotation.Scheduled;

import javax.imageio.IIOImage;
import javax.imageio.ImageIO;
import javax.imageio.ImageWriteParam;
import javax.imageio.ImageWriter;
import javax.imageio.stream.ImageOutputStream;
import java.awt.image.BufferedImage;
import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.time.Instant;

/**
 * An image a player uploads for themselves (their icon, their playmat): reshaped by {@link #shape}, kept in R2 under a
 * key of its own version, {@code <folder>/<userId>/<seconds>.jpg} (the one before is deleted). Which users have one, and
 * its key, is in its own collection; one saved before keys has only its version ({@code <folder>/<userId>.jpg?v=…}).
 * The images of users that no longer exist are deleted every hour.
 */
public abstract class UserImageStore {

    private static final Logger log = LoggerFactory.getLogger(UserImageStore.class);

    private final R2Service r2;
    private final MongoTemplate mongo;
    private final String folder;
    private final String collection;

    protected UserImageStore(R2Service r2, MongoTemplate mongo, String folder, String collection) {
        this.r2 = r2;
        this.mongo = mongo;
        this.folder = folder;
        this.collection = collection;
    }

    /** The image as it is kept, as a JPEG. */
    protected abstract byte[] shape(BufferedImage source) throws IOException;

    /** The key of an image saved before keys: overwritten in place, its version in the address. */
    private String legacyKey(String userId) {
        return folder + "/" + userId + ".jpg";
    }

    /** Stores the user's image from the uploaded file and returns its URL. */
    public String put(String userId, byte[] image) throws IOException {
        BufferedImage source = ImageIO.read(new ByteArrayInputStream(image));
        if (source == null) throw new IllegalArgumentException("El archivo no es una imagen JPG, PNG, GIF o BMP");
        byte[] jpeg = shape(source);
        long version = Instant.now().getEpochSecond();
        String key = folder + "/" + userId + "/" + version + ".jpg";
        r2.put(key, jpeg, "image/jpeg");
        Document before = mongo.findById(userId, Document.class, collection);
        mongo.upsert(Query.query(Criteria.where("_id").is(userId)), Update.update("version", version).set("key", key), collection);
        if (before != null) dropImage(userId, before, key);
        return PublicImages.url(key);
    }

    /** The user's image URL, or null when they have none. */
    public String urlOf(String userId) {
        if (userId == null) return null;
        Document doc = mongo.findById(userId, Document.class, collection);
        if (doc == null) return null;
        String key = doc.getString("key");
        if (key != null) return PublicImages.url(key);
        return PublicImages.url(legacyKey(userId)) + "?v=" + ((Number) doc.get("version")).longValue();
    }

    public void delete(String userId) {
        Document doc = mongo.findById(userId, Document.class, collection);
        if (doc != null) dropImage(userId, doc, null);
        mongo.remove(Query.query(Criteria.where("_id").is(userId)), collection);
    }

    /** Deletes from R2 the image a record points to (its key, or the one of before keys) unless it is the one kept. */
    private void dropImage(String userId, Document doc, String kept) {
        String key = doc.getString("key");
        String gone = key != null ? key : legacyKey(userId);
        if (!gone.equals(kept)) r2.delete(gone);
    }

    /** Every hour: the images of users that no longer exist are deleted. */
    @Scheduled(initialDelay = 120_000, fixedDelay = 3_600_000)
    public void deleteOrphans() {
        // No users seen (another database, or it could not be read): nothing is deleted
        if (mongo.estimatedCount("users") == 0) return;
        for (Document doc : mongo.findAll(Document.class, collection)) {
            String userId = String.valueOf(doc.get("_id"));
            if (userExists(userId)) continue;
            try {
                delete(userId);
                log.info("Deleted the {} image of removed user {}", folder, userId);
            } catch (Exception e) {
                log.warn("Could not delete the {} image of removed user {}: {}", folder, userId, e.toString());
            }
        }
    }

    private boolean userExists(String userId) {
        Criteria byId = ObjectId.isValid(userId)
                ? new Criteria().orOperator(Criteria.where("_id").is(new ObjectId(userId)), Criteria.where("_id").is(userId))
                : Criteria.where("_id").is(userId);
        return mongo.exists(Query.query(byId), "users");
    }

    /** The image as a JPEG of the given quality. */
    protected static byte[] jpeg(BufferedImage image, float quality) throws IOException {
        ImageWriter writer = ImageIO.getImageWritersByFormatName("jpg").next();
        ImageWriteParam param = writer.getDefaultWriteParam();
        param.setCompressionMode(ImageWriteParam.MODE_EXPLICIT);
        param.setCompressionQuality(quality);
        ByteArrayOutputStream bytes = new ByteArrayOutputStream();
        try (ImageOutputStream stream = ImageIO.createImageOutputStream(bytes)) {
            writer.setOutput(stream);
            writer.write(null, new IIOImage(image, null, null), param);
        } finally {
            writer.dispose();
        }
        return bytes.toByteArray();
    }
}
