package com.towinly.common.service;

import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;
import org.springframework.web.multipart.MultipartFile;
import software.amazon.awssdk.core.sync.RequestBody;
import software.amazon.awssdk.services.s3.S3Client;
import software.amazon.awssdk.services.s3.model.PutObjectRequest;
import software.amazon.awssdk.services.s3.presigner.S3Presigner;
import software.amazon.awssdk.services.s3.presigner.model.GetObjectPresignRequest;

import java.io.IOException;
import java.net.URI;
import java.net.URISyntaxException;
import java.time.Duration;
import java.util.Map;
import java.util.UUID;
import java.util.regex.Pattern;

@Slf4j
@Service
@RequiredArgsConstructor
public class S3Service {

    private final S3Client s3Client;
    private final S3Presigner s3Presigner;

    @Value("${aws.s3.bucket:towin-photos}")
    private String bucket;

    @Value("${aws.region:us-east-1}")
    private String region;

    // Allowed image extensions → canonical MIME types (server-controlled, not client-supplied)
    private static final Map<String, String> ALLOWED_IMAGE_TYPES = Map.of(
            ".jpg",  "image/jpeg",
            ".jpeg", "image/jpeg",
            ".png",  "image/png",
            ".gif",  "image/gif",
            ".webp", "image/webp"
    );

    // Allowed document extensions → canonical MIME types
    private static final Map<String, String> ALLOWED_DOC_TYPES = Map.of(
            ".pdf",  "application/pdf",
            ".jpg",  "image/jpeg",
            ".jpeg", "image/jpeg",
            ".png",  "image/png"
    );

    public String uploadDocument(UUID userId, MultipartFile file) {
        String extension = validateExtension(file.getOriginalFilename(), ALLOWED_DOC_TYPES);
        String mimeType = ALLOWED_DOC_TYPES.get(extension);
        String key = "documents/" + userId + "/" + UUID.randomUUID() + extension;
        try {
            byte[] bytes = extension.equals(".pdf") ? file.getBytes() : ImageMetadata.strip(file.getBytes());
            PutObjectRequest request = PutObjectRequest.builder()
                    .bucket(bucket).key(key)
                    .contentType(mimeType)
                    .contentLength((long) bytes.length)
                    .build();
            s3Client.putObject(request, RequestBody.fromBytes(bytes));
        } catch (IOException e) {
            throw new IllegalStateException("Failed to upload document", e);
        }
        return "https://" + bucket + ".s3." + region + ".amazonaws.com/" + key;
    }

    public String uploadPhoto(UUID userId, MultipartFile file) {
        String extension = validateExtension(file.getOriginalFilename(), ALLOWED_IMAGE_TYPES);
        String mimeType = ALLOWED_IMAGE_TYPES.get(extension);
        String key = "photos/" + userId + "/" + UUID.randomUUID() + extension;
        try {
            byte[] bytes = ImageMetadata.strip(file.getBytes());
            PutObjectRequest request = PutObjectRequest.builder()
                    .bucket(bucket)
                    .key(key)
                    .contentType(mimeType)
                    .contentLength((long) bytes.length)
                    .build();
            s3Client.putObject(request, RequestBody.fromBytes(bytes));
        } catch (IOException e) {
            throw new IllegalStateException("Failed to upload photo", e);
        }
        return "https://" + bucket + ".s3." + region + ".amazonaws.com/" + key;
    }

    // Always call this before returning any S3 URL in an API response.
    // Raw S3 URLs are private (403) — this generates a signed URL the browser can load:
    // seven days for a photo, one hour for an ID document.
    public String presignedUrl(String rawUrl) {
        if (rawUrl == null || rawUrl.isBlank()) return null;
        String key = objectKeyOf(rawUrl);
        if (key == null) return rawUrl;   // not ours to sign — hand it back untouched
        try {
            GetObjectPresignRequest presignRequest = GetObjectPresignRequest.builder()
                    .signatureDuration(key.startsWith("documents/") ? Duration.ofHours(1) : Duration.ofDays(7))
                    .getObjectRequest(r -> r.bucket(bucket).key(key))
                    .build();
            return s3Presigner.presignGetObject(presignRequest).url().toString();
        } catch (Exception e) {
            return rawUrl;
        }
    }

    /** Deletes a file this member uploaded. Anybody else's file is left alone. */
    public void deleteFile(UUID ownerId, String url) {
        if (!isUploadedBy(ownerId, url)) return;
        String key = objectKeyOf(url);
        try {
            s3Client.deleteObject(b -> b.bucket(bucket).key(key));
        } catch (Exception e) {
            log.warn("Could not delete a stored file for {}: {}", ownerId, e.getMessage());
        }
    }

    /** True when the address is a photo or document this member uploaded to our own storage. */
    public boolean isUploadedBy(UUID ownerId, String url) {
        String key = url == null ? null : objectKeyOf(url);
        return key != null
                && !key.contains("..")
                && (key.startsWith("photos/" + ownerId + "/") || key.startsWith("documents/" + ownerId + "/"));
    }

    private String objectKeyOf(String url) {
        URI address;
        try {
            address = new URI(url);
        } catch (URISyntaxException notAnAddress) {
            return null;
        }
        boolean ours = "https".equals(address.getScheme())
                && address.getHost() != null
                && address.getHost().matches(Pattern.quote(bucket) + "\\.s3(\\.[a-z0-9-]+)?\\.amazonaws\\.com")
                && address.getRawUserInfo() == null
                && address.getPort() == -1
                && address.getRawFragment() == null;
        if (!ours || address.getPath().length() < 2) return null;
        return address.getPath().substring(1);
    }

    private String validateExtension(String filename, Map<String, String> allowed) {
        if (filename == null || !filename.contains("."))
            throw new IllegalArgumentException("File must have an extension");
        String ext = filename.substring(filename.lastIndexOf('.')).toLowerCase();
        if (!allowed.containsKey(ext))
            throw new IllegalArgumentException("File type not allowed: " + ext);
        return ext;
    }
}
