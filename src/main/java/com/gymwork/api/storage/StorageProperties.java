package com.gymwork.api.storage;

import java.time.Duration;
import org.springframework.boot.context.properties.ConfigurationProperties;

/**
 * @param localDir pasta dos arquivos quando não há bucket (fora da pasta servida pela aplicação)
 * @param urlSecret segredo HMAC das URLs assinadas (mínimo 32 caracteres em produção)
 * @param urlTtl validade das URLs assinadas
 * @param s3 bucket S3/R2; com {@code bucket} preenchido substitui a pasta local
 */
@ConfigurationProperties(prefix = "app.storage")
public record StorageProperties(String localDir, String urlSecret, Duration urlTtl, S3 s3) {

    /**
     * @param bucket nome do bucket (vazio = armazenamento em disco)
     * @param endpoint URL da API S3 (no R2: {@code https://<account-id>.r2.cloudflarestorage.com})
     * @param region região de assinatura ({@code auto} no R2)
     */
    public record S3(String bucket, String endpoint, String region, String accessKey, String secretKey) {

        public boolean enabled() {
            return bucket != null && !bucket.isBlank();
        }
    }

    public boolean s3Enabled() {
        return s3 != null && s3.enabled();
    }
}
