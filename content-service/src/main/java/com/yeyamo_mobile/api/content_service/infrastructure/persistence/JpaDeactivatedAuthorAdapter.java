package com.yeyamo_mobile.api.content_service.infrastructure.persistence;

import java.time.Instant;

import org.springframework.stereotype.Component;

import com.yeyamo_mobile.api.content_service.domain.port.AuthorLifecycleState;
import com.yeyamo_mobile.api.content_service.domain.port.DeactivatedAuthorRepository;

@Component
public class JpaDeactivatedAuthorAdapter implements DeactivatedAuthorRepository {

    private final SpringDeactivatedAuthorRepository rows;

    public JpaDeactivatedAuthorAdapter(SpringDeactivatedAuthorRepository rows) {
        this.rows = rows;
    }

    @Override
    public AuthorLifecycleState state(String authorId) {
        if (authorId == null || authorId.isBlank()) return AuthorLifecycleState.UNKNOWN;
        return rows.findById(authorId)
                .map(row -> new AuthorLifecycleState(row.isMasked(), row.isErased(), row.getLastEventAt()))
                .orElse(AuthorLifecycleState.UNKNOWN);
    }

    /** La ligne est reecrite en place : un rejeu ne cree pas de doublon. */
    @Override
    public void save(String authorId, boolean masked, boolean erased, Instant lastEventAt) {
        if (authorId == null || authorId.isBlank()) return;
        DeactivatedAuthorEntity row = rows.findById(authorId)
                .orElseGet(() -> new DeactivatedAuthorEntity(authorId, masked, erased, lastEventAt));
        row.setMasked(masked);
        row.setErased(erased);
        row.setLastEventAt(lastEventAt);
        rows.save(row);
    }

    @Override
    public boolean isDeactivated(String authorId) {
        return authorId != null && !authorId.isBlank()
                && rows.findById(authorId).map(DeactivatedAuthorEntity::isMasked).orElse(false);
    }
}
