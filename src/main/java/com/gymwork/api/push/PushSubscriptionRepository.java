package com.gymwork.api.push;

import java.util.Optional;
import java.util.UUID;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.Repository;
import org.springframework.data.repository.query.Param;
import org.springframework.transaction.annotation.Transactional;

public interface PushSubscriptionRepository extends Repository<PushSubscription, UUID> {

    PushSubscription save(PushSubscription subscription);

    Optional<PushSubscription> findByEndpoint(String endpoint);

    Optional<PushSubscription> findByUserIdAndEndpoint(UUID userId, String endpoint);

    long countByUserId(UUID userId);

    /** Chamado também fora de requisição (aviso que voltou 404/410 do serviço de push). */
    @Transactional
    @Modifying(flushAutomatically = true, clearAutomatically = true)
    @Query("delete from PushSubscription s where s.endpoint = :endpoint")
    int deleteByEndpoint(@Param("endpoint") String endpoint);

    @Transactional
    @Modifying(flushAutomatically = true, clearAutomatically = true)
    @Query("delete from PushSubscription s where s.userId = :userId and s.endpoint = :endpoint")
    int deleteByUserIdAndEndpoint(@Param("userId") UUID userId, @Param("endpoint") String endpoint);

    @Modifying(flushAutomatically = true, clearAutomatically = true)
    @Query("delete from PushSubscription s where s.userId = :userId")
    void deleteAllByUserId(@Param("userId") UUID userId);
}
