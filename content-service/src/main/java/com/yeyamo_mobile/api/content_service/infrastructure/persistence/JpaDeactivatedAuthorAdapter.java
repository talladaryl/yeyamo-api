package com.yeyamo_mobile.api.content_service.infrastructure.persistence;

import org.springframework.stereotype.Component;

import com.yeyamo_mobile.api.content_service.domain.port.DeactivatedAuthorRepository;

@Component
public class JpaDeactivatedAuthorAdapter implements DeactivatedAuthorRepository {

    private final SpringDeactivatedAuthorRepository rows;

    public JpaDeactivatedAuthorAdapter(SpringDeactivatedAuthorRepository rows) {
        this.rows = rows;
    }

    /** Idempotent : la cle est l'identifiant, un rejeu reecrit la meme ligne. */
    @Override
    public void deactivate(String authorId) {
        if (authorId == null || authorId.isBlank()) return;
        if (rows.existsById(authorId)) return;
        rows.save(new DeactivatedAuthorEntity(authorId));
    }

    /** Idempotent : supprimer une ligne absente ne leve rien. */
    @Override
    public void reactivate(String authorId) {
        if (authorId == null || authorId.isBlank()) return;
        rows.deleteById(authorId);
    }

    @Override
    public boolean isDeactivated(String authorId) {
        return authorId != null && !authorId.isBlank() && rows.existsById(authorId);
    }
}
