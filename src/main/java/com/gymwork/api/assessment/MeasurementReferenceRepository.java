package com.gymwork.api.assessment;

import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.Repository;
import org.springframework.data.repository.query.Param;

public interface MeasurementReferenceRepository extends Repository<MeasurementReference, UUID> {

    MeasurementReference save(MeasurementReference reference);

    void delete(MeasurementReference reference);

    List<MeasurementReference> findAllByUserIdOrderByType(UUID userId);

    Optional<MeasurementReference> findByUserIdAndType(UUID userId, MeasurementType type);

    @Modifying(flushAutomatically = true, clearAutomatically = true)
    @Query("delete from MeasurementReference r where r.userId = :userId")
    void deleteAllByUserId(@Param("userId") UUID userId);
}
