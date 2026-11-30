package com.drive.drive_manager.service;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;
import org.springframework.beans.factory.annotation.Value;
import software.amazon.awssdk.core.sync.RequestBody;
import software.amazon.awssdk.services.s3.S3Client;
import software.amazon.awssdk.services.s3.model.CopyObjectRequest;
import software.amazon.awssdk.services.s3.model.DeleteObjectRequest;
import software.amazon.awssdk.services.s3.model.GetObjectRequest;
import software.amazon.awssdk.services.s3.model.HeadObjectResponse;
import software.amazon.awssdk.services.s3.model.HeadObjectRequest;
import software.amazon.awssdk.services.s3.model.ListObjectsV2Request;
import software.amazon.awssdk.services.s3.model.ListObjectsV2Response;
import software.amazon.awssdk.services.s3.model.MetadataDirective;
import software.amazon.awssdk.services.s3.model.PutObjectRequest;
import software.amazon.awssdk.services.s3.model.S3Object;

import java.util.List;

/**
 * The images' bucket (Cloudflare R2), by full key. Every image is uploaded under a key of its own version
 * ({@code <kind>/<owner>/<ms>.<ext>}) and with {@link #CACHE_CONTROL}: the same address is always the same picture.
 * Its public address is {@link PublicImages#url}.
 */
@Service
public class R2Service {

    private static final Logger logger = LoggerFactory.getLogger(R2Service.class);
    /** Every key is versioned: the same address is always the same image, kept for good. */
    static final String CACHE_CONTROL = "public, max-age=31536000, immutable";

    private final S3Client r2Client;

    @Value("${r2.bucket-name}")
    private String bucketName;

    public R2Service(S3Client r2Client) {
        this.r2Client = r2Client;
    }

    /** Uploads an object under the key, with its media type and the long cache header. */
    public void put(String key, byte[] content, String contentType) {
        r2Client.putObject(
                PutObjectRequest.builder()
                        .bucket(bucketName)
                        .key(key)
                        .contentType(contentType)
                        .cacheControl(CACHE_CONTROL)
                        .contentLength((long) content.length)
                        .build(),
                RequestBody.fromBytes(content));
        logger.info("Uploaded to R2: {}", key);
    }

    /** An object's bytes by its key. */
    public byte[] get(String key) {
        return r2Client.getObjectAsBytes(GetObjectRequest.builder().bucket(bucketName).key(key).build()).asByteArray();
    }

    /** Deletes an object by its key. Silently ignores if it does not exist. */
    public void delete(String key) {
        r2Client.deleteObject(DeleteObjectRequest.builder().bucket(bucketName).key(key).build());
        logger.info("Deleted from R2: {}", key);
    }

    /** A page of keys under the prefix, after the given key (null: from the first): at most 1000. */
    public List<String> list(String prefix, String after, int max) {
        ListObjectsV2Request.Builder request = ListObjectsV2Request.builder().bucket(bucketName).prefix(prefix).maxKeys(max);
        if (after != null && !after.isBlank()) request.startAfter(after);
        ListObjectsV2Response page = r2Client.listObjectsV2(request.build());
        return page.contents().stream().map(S3Object::key).toList();
    }

    /**
     * Gives an object the long cache header, keeping its media type (copies it onto itself with new metadata): false
     * when it had it already, so nothing was written.
     */
    public boolean ensureCacheControl(String key) {
        HeadObjectResponse head = r2Client.headObject(HeadObjectRequest.builder().bucket(bucketName).key(key).build());
        if (CACHE_CONTROL.equals(head.cacheControl())) return false;
        r2Client.copyObject(CopyObjectRequest.builder()
                .sourceBucket(bucketName).sourceKey(key)
                .destinationBucket(bucketName).destinationKey(key)
                .metadataDirective(MetadataDirective.REPLACE)
                .contentType(head.contentType())
                .cacheControl(CACHE_CONTROL)
                .build());
        return true;
    }
}
