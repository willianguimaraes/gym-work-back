package com.gymwork.api.push;

import com.gymwork.api.common.exception.InvalidFieldException;
import com.gymwork.api.common.exception.ResourceNotFoundException;
import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ScheduledFuture;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.scheduling.TaskScheduler;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import tools.jackson.databind.json.JsonMapper;

/**
 * Inscrições de notificação e o aviso de fim de descanso.
 *
 * <p>O aviso fica agendado em memória (um por usuário: começar outro descanso substitui o anterior).
 * Se a API reiniciar no meio de um descanso o aviso se perde; o cronômetro do app continua certo.
 */
@Service
public class PushService {

    private static final Logger log = LoggerFactory.getLogger(PushService.class);

    /** Descanso mais longo aceito: evita agendar avisos esquecidos para horas depois. */
    static final Duration MAX_REST = Duration.ofMinutes(30);

    /**
     * Serviços de push dos navegadores. A API só envia para esses hosts: o endpoint vem do
     * aparelho, e sem a lista qualquer URL viraria destino de requisições do servidor.
     */
    private static final List<String> PUSH_HOSTS = List.of(
            "push.apple.com", "fcm.googleapis.com", "android.googleapis.com",
            "push.services.mozilla.com", "notify.windows.com");

    private final PushSubscriptionRepository repository;
    private final WebPushClient client;
    private final PushProperties properties;
    private final TaskScheduler scheduler;
    private final Clock clock;
    private final JsonMapper json;
    private final Map<UUID, ScheduledFuture<?>> restAlarms = new ConcurrentHashMap<>();

    public PushService(
            PushSubscriptionRepository repository,
            WebPushClient client,
            PushProperties properties,
            TaskScheduler scheduler,
            Clock clock,
            JsonMapper json) {
        this.repository = repository;
        this.client = client;
        this.properties = properties;
        this.scheduler = scheduler;
        this.clock = clock;
        this.json = json;
    }

    public record Config(boolean enabled, String publicKey) {
    }

    public Config config() {
        return properties.enabled() ? new Config(true, properties.publicKey().trim()) : new Config(false, null);
    }

    /** Grava (ou atualiza) a inscrição deste aparelho para o usuário. */
    @Transactional
    public void subscribe(UUID userId, String endpoint, String p256dh, String auth) {
        requireEnabled();
        requirePushEndpoint(endpoint);
        requireKey("keys.p256dh", p256dh, 65);
        requireKey("keys.auth", auth, 16);
        repository.findByEndpoint(endpoint).ifPresentOrElse(
                existing -> existing.update(userId, p256dh, auth),
                () -> repository.save(new PushSubscription(userId, endpoint, p256dh, auth)));
    }

    @Transactional
    public void unsubscribe(UUID userId, String endpoint) {
        repository.deleteByUserIdAndEndpoint(userId, endpoint);
    }

    /** Agenda o aviso "descanso acabou" para o aparelho de {@code endpoint}. */
    @Transactional(readOnly = true)
    public void scheduleRestEnd(UUID userId, String endpoint, Instant endsAt, String label) {
        requireEnabled();
        PushSubscription subscription = repository.findByUserIdAndEndpoint(userId, endpoint)
                .orElseThrow(() -> new ResourceNotFoundException("Aparelho sem notificações ativadas"));
        Instant now = clock.instant();
        if (endsAt.isAfter(now.plus(MAX_REST))) {
            throw new InvalidFieldException("endsAt", "Descanso maior que 30 minutos");
        }
        WebPushClient.Target target = new WebPushClient.Target(
                subscription.getEndpoint(), subscription.getP256dh(), subscription.getAuth());
        byte[] payload = restEndPayload(label);
        Instant fireAt = endsAt.isBefore(now) ? now : endsAt;
        ScheduledFuture<?> alarm = scheduler.schedule(() -> fire(target, payload), fireAt);
        ScheduledFuture<?> previous = restAlarms.put(userId, alarm);
        if (previous != null) {
            previous.cancel(false);
        }
    }

    public void cancelRestEnd(UUID userId) {
        ScheduledFuture<?> alarm = restAlarms.remove(userId);
        if (alarm != null) {
            alarm.cancel(false);
        }
    }

    /** Exclusão de conta: cancela o aviso pendente e apaga as inscrições. */
    void deleteUserData(UUID userId) {
        cancelRestEnd(userId);
        repository.deleteAllByUserId(userId);
    }

    boolean hasPendingRestEnd(UUID userId) {
        ScheduledFuture<?> alarm = restAlarms.get(userId);
        return alarm != null && !alarm.isDone();
    }

    private void fire(WebPushClient.Target target, byte[] payload) {
        client.send(target, payload).whenComplete((result, error) -> {
            if (error != null) {
                log.warn("Falha ao enviar aviso de descanso: {}", error.getMessage());
            } else if (result.status() == 404 || result.status() == 410) {
                // o aparelho desinstalou o app ou revogou a permissão
                repository.deleteByEndpoint(target.endpoint());
            } else if (result.status() >= 400) {
                log.warn("Serviço de push recusou o aviso de descanso: HTTP {} {}", result.status(), result.reason());
            }
        });
    }

    private byte[] restEndPayload(String label) {
        String body = label == null || label.isBlank() ? "Hora da próxima série" : "Próxima série: " + label.strip();
        return json.writeValueAsString(Map.of(
                        "type", "rest-end",
                        "title", "Descanso acabou",
                        "body", body,
                        "tag", "rest-end"))
                .getBytes(StandardCharsets.UTF_8);
    }

    private void requireEnabled() {
        if (!properties.enabled()) {
            throw new ResourceNotFoundException("Notificações não configuradas no servidor");
        }
    }

    private static void requirePushEndpoint(String endpoint) {
        URI uri;
        try {
            uri = URI.create(endpoint);
        } catch (IllegalArgumentException e) {
            throw new InvalidFieldException("endpoint", "Endereço de notificação inválido");
        }
        String host = uri.getHost();
        boolean known = "https".equals(uri.getScheme()) && host != null
                && PUSH_HOSTS.stream().anyMatch(allowed -> host.equals(allowed) || host.endsWith("." + allowed));
        if (!known) {
            throw new InvalidFieldException("endpoint", "Serviço de notificação não suportado");
        }
    }

    private static void requireKey(String field, String value, int bytes) {
        try {
            if (WebPushCrypto.fromB64(value).length == bytes) {
                return;
            }
        } catch (IllegalArgumentException e) {
            // cai no erro abaixo
        }
        throw new InvalidFieldException(field, "Chave de notificação inválida");
    }
}
