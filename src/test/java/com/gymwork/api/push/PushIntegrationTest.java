package com.gymwork.api.push;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.argThat;
import static org.mockito.Mockito.after;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.timeout;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.gymwork.api.support.ApiClient;
import com.gymwork.api.support.IntegrationTest;
import java.nio.charset.StandardCharsets;
import java.security.KeyPair;
import java.security.interfaces.ECPrivateKey;
import java.security.interfaces.ECPublicKey;
import java.time.Instant;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.context.bean.override.mockito.MockitoBean;

/** Aviso de fim de descanso: o serviço de push (Apple/Google) é substituído por um mock. */
class PushIntegrationTest extends IntegrationTest {

    private static final KeyPair VAPID = newKeyPair();
    private static final String PUBLIC_KEY =
            WebPushCrypto.b64(WebPushCrypto.rawPublicKey((ECPublicKey) VAPID.getPublic()));

    @DynamicPropertySource
    static void vapid(DynamicPropertyRegistry registry) {
        registry.add("app.push.public-key", () -> PUBLIC_KEY);
        registry.add("app.push.private-key",
                () -> WebPushCrypto.b64(WebPushCrypto.rawPrivateKey((ECPrivateKey) VAPID.getPrivate())));
    }

    private static KeyPair newKeyPair() {
        try {
            return WebPushCrypto.newKeyPair();
        } catch (Exception e) {
            throw new IllegalStateException(e);
        }
    }

    @MockitoBean
    private WebPushClient pushClient;

    @Autowired
    private JdbcTemplate jdbc;

    private String email;
    private ApiClient api;
    private String endpoint;

    @BeforeEach
    void setUp() throws Exception {
        email = uniqueEmail();
        api = new ApiClient(mvc, register(email));
        endpoint = "https://web.push.apple.com/" + UUID.randomUUID();
        when(pushClient.send(any(), any())).thenReturn(result(201));
    }

    private static CompletableFuture<WebPushClient.Result> result(int status) {
        return CompletableFuture.completedFuture(new WebPushClient.Result(status, ""));
    }

    private String subscription(String url) throws Exception {
        String p256dh = WebPushCrypto.b64(WebPushCrypto.rawPublicKey((ECPublicKey) newKeyPair().getPublic()));
        return """
                {"endpoint":"%s","keys":{"p256dh":"%s","auth":"%s"}}
                """.formatted(url, p256dh, WebPushCrypto.b64(new byte[16]));
    }

    private String alarm(Instant endsAt, String label) {
        return "{\"endpoint\":\"%s\",\"endsAt\":\"%s\",\"label\":\"%s\"}".formatted(endpoint, endsAt, label);
    }

    private long subscriptions(String url) {
        return jdbc.queryForObject("select count(*) from push_subscriptions where endpoint = ?", Long.class, url);
    }

    @Test
    void exposesPublicKeyAndValidatesSubscriptions() throws Exception {
        api.get("/api/push/config")
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.enabled").value(true))
                .andExpect(jsonPath("$.publicKey").value(PUBLIC_KEY));

        // só serviços de push conhecidos, por https (o servidor faz requisições para esse endereço)
        api.put("/api/push/subscription", subscription("https://evil.example.com/x"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.errors.endpoint").exists());
        api.put("/api/push/subscription", subscription("http://web.push.apple.com/x"))
                .andExpect(status().isBadRequest());
        api.put("/api/push/subscription",
                        "{\"endpoint\":\"%s\",\"keys\":{\"p256dh\":\"abc\",\"auth\":\"abc\"}}".formatted(endpoint))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.errors['keys.p256dh']").exists());

        api.put("/api/push/subscription", subscription(endpoint)).andExpect(status().isNoContent());
        api.put("/api/push/subscription", subscription(endpoint)).andExpect(status().isNoContent());
        assertThat(subscriptions(endpoint)).isOne();

        api.deleteJson("/api/push/subscription", "{\"endpoint\":\"%s\"}".formatted(endpoint))
                .andExpect(status().isNoContent());
        assertThat(subscriptions(endpoint)).isZero();
    }

    @Test
    void sendsRestEndAlarmToThisDevice() throws Exception {
        api.put("/api/push/rest-alarm", alarm(Instant.now().plusSeconds(5), "Supino"))
                .andExpect(status().isNotFound());
        api.put("/api/push/subscription", subscription(endpoint)).andExpect(status().isNoContent());
        api.put("/api/push/rest-alarm", alarm(Instant.now().plusSeconds(3600), "Supino"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.errors.endsAt").exists());

        api.put("/api/push/rest-alarm", alarm(Instant.now().plusMillis(300), "Supino reto"))
                .andExpect(status().isNoContent());

        ArgumentCaptor<byte[]> payload = ArgumentCaptor.forClass(byte[].class);
        verify(pushClient, timeout(5000)).send(argThat(target -> target.endpoint().equals(endpoint)), payload.capture());
        assertThat(new String(payload.getValue(), StandardCharsets.UTF_8))
                .contains("\"title\":\"Descanso acabou\"")
                .contains("\"body\":\"Próxima série: Supino reto\"")
                .contains("\"tag\":\"rest-end\"");
    }

    @Test
    void newRestReplacesPreviousAndCancelStopsIt() throws Exception {
        api.put("/api/push/subscription", subscription(endpoint)).andExpect(status().isNoContent());

        api.put("/api/push/rest-alarm", alarm(Instant.now().plusMillis(800), "Primeiro"))
                .andExpect(status().isNoContent());
        api.put("/api/push/rest-alarm", alarm(Instant.now().plusMillis(1200), "Segundo"))
                .andExpect(status().isNoContent());
        api.delete("/api/push/rest-alarm").andExpect(status().isNoContent());

        verify(pushClient, after(2000).never()).send(any(), any());
    }

    @Test
    void forgetsDevicesThatThePushServiceNoLongerKnows() throws Exception {
        when(pushClient.send(any(), any())).thenReturn(result(410));
        api.put("/api/push/subscription", subscription(endpoint)).andExpect(status().isNoContent());

        api.put("/api/push/rest-alarm", alarm(Instant.now(), "Agachamento")).andExpect(status().isNoContent());

        verify(pushClient, timeout(5000)).send(any(), any());
        long deadline = System.currentTimeMillis() + 5000;
        while (subscriptions(endpoint) > 0 && System.currentTimeMillis() < deadline) {
            Thread.sleep(50);
        }
        assertThat(subscriptions(endpoint)).isZero();
    }

    @Test
    void accountDeletionRemovesSubscriptions() throws Exception {
        api.put("/api/push/subscription", subscription(endpoint)).andExpect(status().isNoContent());
        UUID userId = jdbc.queryForObject("select id from users where email = ?", UUID.class, email);

        api.deleteJson("/api/me", "{\"password\":\"%s\"}".formatted(PASSWORD)).andExpect(status().isNoContent());

        assertThat(jdbc.queryForObject("select count(*) from push_subscriptions where user_id = ?", Long.class, userId))
                .isZero();
    }
}
