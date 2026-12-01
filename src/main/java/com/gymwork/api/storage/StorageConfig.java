package com.gymwork.api.storage;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

/** Escolhe onde as fotos ficam: bucket S3/R2 quando configurado, senão a pasta local. */
@Configuration
class StorageConfig {

    private static final Logger log = LoggerFactory.getLogger(StorageConfig.class);

    @Bean
    StorageService storageService(StorageProperties properties) {
        if (properties.s3Enabled()) {
            StorageProperties.S3 s3 = properties.s3();
            if (isBlank(s3.accessKey()) || isBlank(s3.secretKey()) || isBlank(s3.endpoint())) {
                throw new IllegalStateException(
                        "Bucket configurado sem endpoint ou credenciais (R2_ACCOUNT_ID, R2_ACCESS_KEY_ID, "
                                + "R2_SECRET_ACCESS_KEY)");
            }
            log.info("Fotos no bucket {}", s3.bucket());
            return new S3StorageService(s3);
        }
        log.info("Fotos na pasta local {}", properties.localDir());
        return new LocalStorageService(properties);
    }

    private static boolean isBlank(String value) {
        return value == null || value.isBlank();
    }
}
