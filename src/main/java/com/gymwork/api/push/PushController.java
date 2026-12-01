package com.gymwork.api.push;

import com.gymwork.api.config.OpenApiConfig;
import com.gymwork.api.security.CurrentUserId;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.security.SecurityRequirement;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import java.time.Instant;
import java.util.UUID;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

/** Notificações (Web Push) do aparelho: aviso de fim do descanso com o celular bloqueado. */
@RestController
@RequestMapping("/api/push")
@Tag(name = "Notificações")
@SecurityRequirement(name = OpenApiConfig.BEARER)
public class PushController {

    private final PushService pushService;

    public PushController(PushService pushService) {
        this.pushService = pushService;
    }

    public record Keys(@NotBlank @Size(max = 100) String p256dh, @NotBlank @Size(max = 50) String auth) {
    }

    /** Mesmo formato de {@code PushSubscription.toJSON()} do navegador. */
    public record SubscriptionRequest(@NotBlank @Size(max = 1000) String endpoint, @NotNull @Valid Keys keys) {
    }

    public record EndpointRequest(@NotBlank @Size(max = 1000) String endpoint) {
    }

    public record RestAlarmRequest(
            @NotBlank @Size(max = 1000) String endpoint,
            @NotNull Instant endsAt,
            @Size(max = 120) String label) {
    }

    @GetMapping("/config")
    @Operation(summary = "Se o servidor envia notificações e a chave pública (VAPID) para inscrever o aparelho")
    public PushService.Config config() {
        return pushService.config();
    }

    @PutMapping("/subscription")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    @Operation(summary = "Ativa as notificações neste aparelho")
    public void subscribe(@CurrentUserId UUID userId, @Valid @RequestBody SubscriptionRequest request) {
        pushService.subscribe(userId, request.endpoint(), request.keys().p256dh(), request.keys().auth());
    }

    @DeleteMapping("/subscription")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    @Operation(summary = "Desativa as notificações neste aparelho")
    public void unsubscribe(@CurrentUserId UUID userId, @Valid @RequestBody EndpointRequest request) {
        pushService.unsubscribe(userId, request.endpoint());
    }

    @PutMapping("/rest-alarm")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    @Operation(summary = "Agenda o aviso de fim do descanso (substitui o anterior)")
    public void scheduleRestAlarm(@CurrentUserId UUID userId, @Valid @RequestBody RestAlarmRequest request) {
        pushService.scheduleRestEnd(userId, request.endpoint(), request.endsAt(), request.label());
    }

    @DeleteMapping("/rest-alarm")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    @Operation(summary = "Cancela o aviso de fim do descanso (descanso pulado ou treino encerrado)")
    public void cancelRestAlarm(@CurrentUserId UUID userId) {
        pushService.cancelRestEnd(userId);
    }
}
