package com.rag.platform.config;

import jakarta.annotation.PostConstruct;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import software.amazon.awssdk.auth.credentials.AwsBasicCredentials;
import software.amazon.awssdk.auth.credentials.DefaultCredentialsProvider;
import software.amazon.awssdk.auth.credentials.StaticCredentialsProvider;
import software.amazon.awssdk.regions.Region;
import software.amazon.awssdk.services.s3.S3Client;
import software.amazon.awssdk.services.s3.S3ClientBuilder;
import software.amazon.awssdk.services.s3.S3Configuration;
import software.amazon.awssdk.services.s3.model.BucketAlreadyOwnedByYouException;
import software.amazon.awssdk.services.s3.model.CreateBucketRequest;
import software.amazon.awssdk.services.s3.model.HeadBucketRequest;
import software.amazon.awssdk.services.s3.model.NoSuchBucketException;
import software.amazon.awssdk.services.s3.model.S3Exception;

import java.net.URI;

/**
 * AWS S3 (or S3-compatible) client configuration.
 *
 * Credential resolution order:
 *   1. Explicit {@code rag.s3.access-key} / {@code rag.s3.secret-key} when both are set
 *   2. AWS default credentials provider chain (env, system, profile, container, instance)
 *
 * For S3-compatible endpoints (Cloudflare R2, Wasabi, LocalStack, MinIO, Supabase Storage S3 API)
 * provide {@code rag.s3.endpoint} and typically enable {@code path-style-access}.
 */
@Slf4j
@Configuration
@RequiredArgsConstructor
public class S3Config {

    private final AppProperties props;

    @Bean
    public S3Client s3Client() {
        return buildClient();
    }

    private S3Client buildClient() {
        AppProperties.S3 s = props.getS3();
        S3ClientBuilder builder = S3Client.builder().region(Region.of(s.getRegion()));

        if (s.getEndpoint() != null && !s.getEndpoint().isBlank()) {
            builder.endpointOverride(URI.create(s.getEndpoint()));
        }
        if (s.getAccessKey() != null && !s.getAccessKey().isBlank()
                && s.getSecretKey() != null && !s.getSecretKey().isBlank()) {
            builder.credentialsProvider(StaticCredentialsProvider.create(
                    AwsBasicCredentials.create(s.getAccessKey(), s.getSecretKey())));
        } else {
            builder.credentialsProvider(DefaultCredentialsProvider.create());
        }
        if (s.isPathStyleAccess()) {
            builder.serviceConfiguration(S3Configuration.builder()
                    .pathStyleAccessEnabled(true).build());
        }
        return builder.build();
    }

    /**
     * Make sure the configured bucket exists. We try a HEAD first; if it 404s we create it.
     */
    @org.springframework.context.event.EventListener(org.springframework.boot.context.event.ApplicationReadyEvent.class)
    public void ensureBucket() {
        AppProperties.S3 s = props.getS3();
        if (s.getBucket() == null || s.getBucket().isBlank()) {
            log.warn("rag.s3.bucket is not set; skipping bucket check");
            return;
        }
        try (S3Client client = buildClient()) {
            client.headBucket(HeadBucketRequest.builder().bucket(s.getBucket()).build());
            log.info("S3 bucket {} is reachable", s.getBucket());
        } catch (NoSuchBucketException nf) {
            tryCreateBucket(s.getBucket());
        } catch (S3Exception e) {
            if (e.statusCode() == 404) tryCreateBucket(s.getBucket());
            else log.warn("Could not verify S3 bucket {}: {}", s.getBucket(), e.getMessage());
        } catch (Exception e) {
            log.warn("Could not verify S3 bucket {}: {}", s.getBucket(), e.getMessage());
        }
    }

    private void tryCreateBucket(String bucket) {
        try (S3Client client = buildClient()) {
            client.createBucket(CreateBucketRequest.builder().bucket(bucket).build());
            log.info("Created S3 bucket {}", bucket);
        } catch (BucketAlreadyOwnedByYouException ignore) {
            log.info("S3 bucket {} already owned by this account", bucket);
        } catch (Exception e) {
            log.warn("Could not create S3 bucket {}: {}", bucket, e.getMessage());
        }
    }
}
