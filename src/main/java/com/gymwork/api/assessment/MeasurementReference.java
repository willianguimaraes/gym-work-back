package com.gymwork.api.assessment;

import com.gymwork.api.common.domain.BaseEntity;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.Table;
import java.util.UUID;

/** Onde o usuário mede cada circunferência ("3 cm acima do umbigo"), para repetir sempre o mesmo ponto. */
@Entity
@Table(name = "measurement_references")
public class MeasurementReference extends BaseEntity {

    @Column(name = "user_id", nullable = false, updatable = false)
    private UUID userId;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 20, updatable = false)
    private MeasurementType type;

    @Column(nullable = false, length = 200)
    private String note;

    protected MeasurementReference() {
    }

    public MeasurementReference(UUID userId, MeasurementType type, String note) {
        this.userId = userId;
        this.type = type;
        this.note = note;
    }

    void changeNote(String note) {
        this.note = note;
    }

    public MeasurementType getType() {
        return type;
    }

    public String getNote() {
        return note;
    }
}
