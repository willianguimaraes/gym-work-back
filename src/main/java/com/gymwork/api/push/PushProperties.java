package com.gymwork.api.push;

import org.springframework.boot.context.properties.ConfigurationProperties;

/**
 * Chaves VAPID do Web Push (geradas uma vez; ver docs/DEPLOY.md). Sem elas as notificações ficam
 * desligadas e o app só usa o som do cronômetro.
 *
 * @param publicKey chave pública P-256 sem compressão (65 bytes) em base64url
 * @param privateKey chave privada P-256 (32 bytes) em base64url
 * @param subject contato do servidor exigido pelos serviços de push ({@code mailto:} ou URL)
 */
@ConfigurationProperties(prefix = "app.push")
public record PushProperties(String publicKey, String privateKey, String subject) {

    public boolean enabled() {
        return publicKey != null && !publicKey.isBlank() && privateKey != null && !privateKey.isBlank();
    }
}
