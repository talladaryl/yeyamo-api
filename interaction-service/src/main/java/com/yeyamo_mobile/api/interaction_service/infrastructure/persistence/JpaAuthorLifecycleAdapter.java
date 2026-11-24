package com.yeyamo_mobile.api.interaction_service.infrastructure.persistence;

import java.time.Instant;

import org.springframework.stereotype.Component;

import com.yeyamo_mobile.api.interaction_service.domain.model.AuthorLifecycleState;
import com.yeyamo_mobile.api.interaction_service.domain.port.AuthorLifecycleRepository;

@Component
public class JpaAuthorLifecycleAdapter implements AuthorLifecycleRepository {

    private final SpringDeactivatedAuthorRepository rows;

    public JpaAuthorLifecycleAdapter(SpringDeactivatedAuthorRepository rows) {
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
}
