package com.rag.platform.service.storage;

import com.rag.platform.config.AppProperties;
import com.rag.platform.exception.RagException;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import org.springframework.web.multipart.MultipartFile;
import software.amazon.awssdk.core.ResponseInputStream;
import software.amazon.awssdk.core.sync.RequestBody;
import software.amazon.awssdk.services.s3.S3Client;
import software.amazon.awssdk.services.s3.model.DeleteObjectRequest;
import software.amazon.awssdk.services.s3.model.GetObjectRequest;
import software.amazon.awssdk.services.s3.model.GetObjectResponse;
import software.amazon.awssdk.services.s3.model.HeadObjectRequest;
import software.amazon.awssdk.services.s3.model.HeadObjectResponse;
import software.amazon.awssdk.services.s3.model.PutObjectRequest;

import java.io.InputStream;
import java.time.LocalDate;
import java.time.format.DateTimeFormatter;
import java.util.UUID;

/**
 * Object storage service backed by AWS S3 (or any S3-compatible API).
 * Object keys follow {@code yyyy/MM/dd/<uuid>-<filename>}.
 *
 * Streams everything: never loads the file into memory beyond what {@link MultipartFile#getInputStream()}
 * already buffers, and downloads return a raw {@link InputStream} that callers must close.
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class S3StorageService {

    private static final DateTimeFormatter DATE_FMT = DateTimeFormatter.ofPattern("yyyy/MM/dd");

    private final S3Client s3;
    private final AppProperties props;

    public StoredObject store(MultipartFile file) {
        String safeName = sanitize(file.getOriginalFilename());
        String key = LocalDate.now().format(DATE_FMT) + "/" + UUID.randomUUID() + "-" + safeName;
        try (InputStream is = file.getInputStream()) {
            PutObjectRequest req = PutObjectRequest.builder()
                    .bucket(props.getS3().getBucket())
                    .key(key)
                    .contentType(file.getContentType() == null ? "application/octet-stream" : file.getContentType())
                    .contentLength(file.getSize())
                    .build();
            s3.putObject(req, RequestBody.fromInputStream(is, file.getSize()));
            return new StoredObject(key, file.getSize(), file.getContentType(), safeName);
        } catch (Exception e) {
            throw RagException.internal("Failed to store object in S3", e);
        }
    }

    public InputStream open(String objectKey) {
        try {
            ResponseInputStream<GetObjectResponse> resp = s3.getObject(GetObjectRequest.builder()
                    .bucket(props.getS3().getBucket())
                    .key(objectKey)
                    .build());
            return resp;
        } catch (Exception e) {
            throw RagException.internal("Failed to open object from S3: " + objectKey, e);
        }
    }

    public HeadObjectResponse stat(String objectKey) {
        try {
            return s3.headObject(HeadObjectRequest.builder()
                    .bucket(props.getS3().getBucket())
                    .key(objectKey)
                    .build());
        } catch (Exception e) {
            throw RagException.internal("Failed to stat object: " + objectKey, e);
        }
    }

    public void delete(String objectKey) {
        try {
            s3.deleteObject(DeleteObjectRequest.builder()
                    .bucket(props.getS3().getBucket())
                    .key(objectKey)
                    .build());
        } catch (Exception e) {
            log.warn("Failed to delete S3 object {} - {}", objectKey, e.getMessage());
        }
    }

    private String sanitize(String name) {
        if (name == null || name.isBlank()) return "file";
        return name.replaceAll("[^a-zA-Z0-9._-]", "_");
    }

    public record StoredObject(String key, long size, String contentType, String filename) {}
}
