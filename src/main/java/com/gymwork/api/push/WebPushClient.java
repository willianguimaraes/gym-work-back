package com.gymwork.api.push;

import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.security.GeneralSecurityException;
import java.security.interfaces.ECPrivateKey;
import java.time.Clock;
import java.time.Duration;
import java.util.concurrent.CompletableFuture;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;

/**
 * Envia uma mensagem cifrada ao serviço de push do aparelho (Apple, Google, Mozilla…), que a
 * entrega mesmo com o app fechado e o celular bloqueado.
 */
@Component
public class WebPushClient {

    private static final Logger log = LoggerFactory.getLogger(WebPushClient.class);

    /** Destino da mensagem: dados da inscrição do navegador. */
    public record Target(String endpoint, String p256dh, String auth) {
    }

    /** Resposta do serviço de push: 201 = aceito; 404/410 = inscrição não existe mais. */
    public record Result(int status, String reason) {
    }

    /** Se não for entregue em 2 min, o aviso de descanso já não serve: o serviço descarta. */
    static final Duration TTL = Duration.ofMinutes(2);
    private static final Duration JWT_VALIDITY = Duration.ofHours(12);

    private final PushProperties properties;
    private final Clock clock;
    private final HttpClient http;
    private final ECPrivateKey privateKey;

    public WebPushClient(PushProperties properties, Clock clock) {
        this.properties = properties;
        this.clock = clock;
        this.http = HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(10)).build();
        this.privateKey = properties.enabled() ? loadKey(properties.privateKey()) : null;
        String subject = properties.subject() == null ? "" : properties.subject();
        if (privateKey != null && !subject.startsWith("https://") && !subject.startsWith("mailto:")) {
            // a Apple recusa o token (403 BadJwtToken) com sub http://… (ex.: localhost)
            log.warn("VAPID_SUBJECT deve começar com https:// ou mailto: (atual: {}); a Apple recusará os avisos",
                    subject);
        }
    }

    private static ECPrivateKey loadKey(String value) {
        try {
            return WebPushCrypto.privateKey(WebPushCrypto.fromB64(value));
        } catch (GeneralSecurityException | IllegalArgumentException e) {
            throw new IllegalStateException("VAPID_PRIVATE_KEY inválida (esperado: 32 bytes em base64url)", e);
        }
    }

    public CompletableFuture<Result> send(Target target, byte[] payload) {
        if (privateKey == null) {
            return CompletableFuture.failedFuture(new IllegalStateException("Web Push sem chaves VAPID"));
        }
        byte[] body = WebPushCrypto.encrypt(
                payload, WebPushCrypto.fromB64(target.p256dh()), WebPushCrypto.fromB64(target.auth()));
        URI endpoint = URI.create(target.endpoint());
        String audience = endpoint.getScheme() + "://" + endpoint.getRawAuthority();
        long expiresAt = clock.instant().plus(JWT_VALIDITY).getEpochSecond();
        String jwt = WebPushCrypto.vapidJwt(audience, expiresAt, properties.subject(), privateKey);

        HttpRequest request = HttpRequest.newBuilder(endpoint)
                .timeout(Duration.ofSeconds(15))
                .header("TTL", String.valueOf(TTL.toSeconds()))
                .header("Urgency", "high")
                .header("Content-Type", "application/octet-stream")
                .header("Content-Encoding", "aes128gcm")
                .header("Authorization", "vapid t=" + jwt + ", k=" + properties.publicKey().trim())
                .POST(HttpRequest.BodyPublishers.ofByteArray(body))
                .build();
        // em caso de erro o corpo traz o motivo (ex.: Apple {"reason":"BadJwtToken"})
        return http.sendAsync(request, HttpResponse.BodyHandlers.ofString())
                .thenApply(response -> new Result(response.statusCode(), abbreviate(response.body())));
    }

    private static String abbreviate(String body) {
        if (body == null) {
            return "";
        }
        String flat = body.strip().replaceAll("\\s+", " ");
        return flat.length() > 200 ? flat.substring(0, 200) : flat;
    }
}
