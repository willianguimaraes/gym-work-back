package com.gymwork.api.storage;

import java.io.InputStream;
import java.net.URI;
import java.util.Optional;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.core.io.InputStreamResource;
import org.springframework.core.io.Resource;
import software.amazon.awssdk.auth.credentials.AwsBasicCredentials;
import software.amazon.awssdk.auth.credentials.StaticCredentialsProvider;
import software.amazon.awssdk.core.ResponseInputStream;
import software.amazon.awssdk.core.checksums.RequestChecksumCalculation;
import software.amazon.awssdk.core.checksums.ResponseChecksumValidation;
import software.amazon.awssdk.core.sync.RequestBody;
import software.amazon.awssdk.http.urlconnection.UrlConnectionHttpClient;
import software.amazon.awssdk.regions.Region;
import software.amazon.awssdk.services.s3.S3Client;
import software.amazon.awssdk.services.s3.model.GetObjectResponse;
import software.amazon.awssdk.services.s3.model.NoSuchKeyException;
import software.amazon.awssdk.services.s3.model.S3Exception;

/**
 * Arquivos num bucket privado compatível com S3 (Cloudflare R2 em produção). O navegador nunca
 * acessa o bucket: a API lê o arquivo e entrega pelas URLs assinadas de {@link SignedUrlService}.
 */
class S3StorageService implements StorageService, AutoCloseable {

    private static final Logger log = LoggerFactory.getLogger(S3StorageService.class);

    private final S3Client client;
    private final String bucket;

    S3StorageService(StorageProperties.S3 properties) {
        this(S3Client.builder()
                .endpointOverride(URI.create(properties.endpoint()))
                .region(Region.of(properties.region()))
                .credentialsProvider(StaticCredentialsProvider.create(
                        AwsBasicCredentials.create(properties.accessKey(), properties.secretKey())))
                .httpClientBuilder(UrlConnectionHttpClient.builder())
                // R2 e MinIO aceitam endereço por caminho; checksums só quando a operação exige
                .forcePathStyle(true)
                .requestChecksumCalculation(RequestChecksumCalculation.WHEN_REQUIRED)
                .responseChecksumValidation(ResponseChecksumValidation.WHEN_REQUIRED)
                .build(), properties.bucket());
    }

    S3StorageService(S3Client client, String bucket) {
        this.client = client;
        this.bucket = bucket;
    }

    @Override
    public void put(String key, byte[] content) {
        StorageKeys.requireSafe(key);
        client.putObject(b -> b.bucket(bucket).key(key).contentType(StorageKeys.contentType(key)),
                RequestBody.fromBytes(content));
    }

    @Override
    public Optional<Resource> get(String key) {
        StorageKeys.requireSafe(key);
        try {
            ResponseInputStream<GetObjectResponse> stream = client.getObject(b -> b.bucket(bucket).key(key));
            long length = stream.response().contentLength();
            return Optional.of(new SizedStreamResource(stream, length));
        } catch (NoSuchKeyException e) {
            return Optional.empty();
        }
    }

    @Override
    public void delete(String key) {
        StorageKeys.requireSafe(key);
        try {
            client.deleteObject(b -> b.bucket(bucket).key(key));
        } catch (S3Exception e) {
            log.warn("Não foi possível apagar o arquivo {} do bucket: {}", key, e.getMessage());
        }
    }

    @Override
    public void close() {
        client.close();
    }

    /** Stream do bucket com tamanho conhecido (evita ler o arquivo só para medir). */
    private static final class SizedStreamResource extends InputStreamResource {

        private final long length;

        SizedStreamResource(InputStream stream, long length) {
            super(stream);
            this.length = length;
        }

        @Override
        public long contentLength() {
            return length;
        }
    }
}
