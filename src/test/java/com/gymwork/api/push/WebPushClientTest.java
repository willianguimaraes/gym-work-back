package com.gymwork.api.push;

import static org.assertj.core.api.Assertions.assertThat;

import com.sun.net.httpserver.Headers;
import com.sun.net.httpserver.HttpServer;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.security.KeyPair;
import java.security.interfaces.ECPrivateKey;
import java.security.interfaces.ECPublicKey;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicReference;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

/** Requisição enviada ao serviço de push, contra um servidor HTTP local no lugar da Apple/Google. */
class WebPushClientTest {

    private HttpServer server;
    private final AtomicReference<Headers> headers = new AtomicReference<>();
    private final AtomicReference<byte[]> body = new AtomicReference<>();
    private volatile int status = 201;

    @BeforeEach
    void startServer() throws Exception {
        server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        server.createContext("/push/abc", exchange -> {
            headers.set(exchange.getRequestHeaders());
            body.set(exchange.getRequestBody().readAllBytes());
            exchange.sendResponseHeaders(status, -1);
            exchange.close();
        });
        server.start();
    }

    @AfterEach
    void stopServer() {
        server.stop(0);
    }

    @Test
    void sendsEncryptedMessageSignedWithVapid() throws Exception {
        KeyPair vapid = WebPushCrypto.newKeyPair();
        String publicKey = WebPushCrypto.b64(WebPushCrypto.rawPublicKey((ECPublicKey) vapid.getPublic()));
        PushProperties properties = new PushProperties(
                publicKey, WebPushCrypto.b64(WebPushCrypto.rawPrivateKey((ECPrivateKey) vapid.getPrivate())),
                "mailto:dono@gym.test");
        Clock clock = Clock.fixed(Instant.parse("2026-12-01T10:00:00Z"), ZoneOffset.UTC);
        WebPushClient client = new WebPushClient(properties, clock);

        KeyPair device = WebPushCrypto.newKeyPair();
        byte[] auth = new byte[16];
        String endpoint = "http://127.0.0.1:" + server.getAddress().getPort() + "/push/abc";
        WebPushClient.Target target = new WebPushClient.Target(
                endpoint,
                WebPushCrypto.b64(WebPushCrypto.rawPublicKey((ECPublicKey) device.getPublic())),
                WebPushCrypto.b64(auth));
        byte[] message = "{\"title\":\"Descanso acabou\"}".getBytes(StandardCharsets.UTF_8);

        assertThat(client.send(target, message).get(5, TimeUnit.SECONDS).status()).isEqualTo(201);

        Headers sent = headers.get();
        assertThat(sent.getFirst("Content-Encoding")).isEqualTo("aes128gcm");
        assertThat(sent.getFirst("TTL")).isEqualTo("120");
        assertThat(sent.getFirst("Urgency")).isEqualTo("high");
        String authorization = sent.getFirst("Authorization");
        assertThat(authorization).startsWith("vapid t=").endsWith(", k=" + publicKey);
        String claims = new String(java.util.Base64.getUrlDecoder()
                .decode(authorization.substring("vapid t=".length()).split("\\.")[1]), StandardCharsets.UTF_8);
        assertThat(claims).contains("\"aud\":\"http://127.0.0.1:" + server.getAddress().getPort() + "\"")
                .contains("\"exp\":" + Instant.parse("2026-12-01T22:00:00Z").getEpochSecond())
                .contains("\"sub\":\"mailto:dono@gym.test\"");
        assertThat(WebPushCryptoTest.decrypt(body.get(), device, auth)).isEqualTo(message);

        status = 410;
        assertThat(client.send(target, message).get(5, TimeUnit.SECONDS).status()).isEqualTo(410);
    }
}
