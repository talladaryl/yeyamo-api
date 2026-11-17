package com.yeyamo_mobile.api.auth_service.repository;

import java.util.Optional;

import org.springframework.data.jpa.repository.JpaRepository;

import com.yeyamo_mobile.api.auth_service.models.OAuthAccount;

public interface OAuthAccountRepository extends JpaRepository<OAuthAccount, Long> {

    Optional<OAuthAccount> findByProviderAndProviderUserId(String provider, String providerUserId);

    /**
     * Coupe le lien Google ou Apple d'un compte efface.
     *
     * <p>Indispensable : la contrainte d'unicite porte sur
     * {@code (provider, provider_user_id)}, donc sans cette suppression la
     * personne ne pourrait plus jamais se reinscrire avec le meme compte
     * Google.</p>
     */
    void deleteByUserId(Long userId);
}
