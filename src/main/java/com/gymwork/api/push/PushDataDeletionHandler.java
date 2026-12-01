package com.gymwork.api.push;

import com.gymwork.api.user.UserDataDeletionHandler;
import java.util.UUID;
import org.springframework.core.annotation.Order;
import org.springframework.stereotype.Component;

/** Exclusão de conta: cancela o aviso de descanso pendente e apaga as inscrições de notificação. */
@Component
@Order(30)
class PushDataDeletionHandler implements UserDataDeletionHandler {

    private final PushService pushService;

    PushDataDeletionHandler(PushService pushService) {
        this.pushService = pushService;
    }

    @Override
    public void deleteUserData(UUID userId) {
        pushService.deleteUserData(userId);
    }
}
