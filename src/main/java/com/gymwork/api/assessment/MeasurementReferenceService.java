package com.gymwork.api.assessment;

import java.util.EnumMap;
import java.util.Map;
import java.util.UUID;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/** Pontos de referência pessoais das medidas (um texto curto por medida). */
@Service
public class MeasurementReferenceService {

    private final MeasurementReferenceRepository repository;

    public MeasurementReferenceService(MeasurementReferenceRepository repository) {
        this.repository = repository;
    }

    @Transactional(readOnly = true)
    public Map<MeasurementType, String> list(UUID userId) {
        Map<MeasurementType, String> references = new EnumMap<>(MeasurementType.class);
        repository.findAllByUserIdOrderByType(userId).forEach(r -> references.put(r.getType(), r.getNote()));
        return references;
    }

    /** Grava a referência da medida; texto vazio apaga. Devolve todas as referências do usuário. */
    @Transactional
    public Map<MeasurementType, String> save(UUID userId, MeasurementType type, String note) {
        String text = note == null ? "" : note.strip();
        repository.findByUserIdAndType(userId, type).ifPresentOrElse(
                existing -> {
                    if (text.isEmpty()) {
                        repository.delete(existing);
                    } else {
                        existing.changeNote(text);
                    }
                },
                () -> {
                    if (!text.isEmpty()) {
                        repository.save(new MeasurementReference(userId, type, text));
                    }
                });
        return list(userId);
    }
}
