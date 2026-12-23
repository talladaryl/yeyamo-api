package com.yeyamo_mobile.api.auth_service.event;

import java.util.UUID;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.kafka.annotation.KafkaListener;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.yeyamo_mobile.api.auth_service.models.User;
import com.yeyamo_mobile.api.auth_service.repository.UserRepository;

/**
 * Aligne le pays du compte sur celui du profil (T2-A 4.2 c).
 *
 * <p><strong>Les deux copies divergeaient.</strong> En production, le compte
 * auth 4 porte {@code CM} et son profil social porte {@code BJ}. Rien ne les
 * rapprochait : {@code users.country_code} est ecrit a l'inscription puis plus
 * jamais, et {@code user_profiles.country_code} est ecrit par
 * {@code PUT /users/me/location}. Deux verites pour une meme donnee, et aucune
 * des deux n'etait declaree principale.</p>
 *
 * <p><strong>La source de verite est le PROFIL.</strong> Trois raisons :
 * toutes les decisions qui dependent du pays lisent le profil -- l'application
 * appelle {@code /users/me} au demarrage et en tire la configuration pays, donc
 * les droits de publication ; le profil est la seule copie que la personne peut
 * modifier, par le reglage « Pays » ; et auth-service n'expose AUCUNE route pour
 * changer la sienne, donc il ne peut structurellement pas etre la source.</p>
 *
 * <p>Ce consommateur ne fait donc que recopier, dans un seul sens. Il
 * n'EFFACE jamais : un evenement sans pays laisse la valeur en place -- un
 * profil efface vide sa localisation, et cela ne doit pas effacer celle du
 * compte, qui sert encore a la suppression differee.</p>
 *
 * <p>Groupe de consommateurs distinct : il lit le meme sujet que la projection
 * d'administration et que le consommateur de cycle de vie, sans leur prendre
 * leurs messages.</p>
 */
@Component
public class UserCountrySyncConsumer {
    private static final Logger log = LoggerFactory.getLogger(UserCountrySyncConsumer.class);

    private final ObjectMapper objectMapper;
    private final UserRepository users;

    public UserCountrySyncConsumer(ObjectMapper objectMapper, UserRepository users) {
        this.objectMapper = objectMapper;
        this.users = users;
    }

    @KafkaListener(topics = "${yeyamo.kafka.topics.user-events:user-events}",
            groupId = "${spring.kafka.consumer.group-id:auth-service}-country-sync")
    @Transactional
    public void consume(String raw) throws Exception {
        JsonNode event = objectMapper.readTree(raw);
        String type = event.path("eventType").asText();
        if (!"profile.location_updated".equals(type) && !"UserLocationUpdated".equals(type)) return;

        JsonNode payload = event.path("payload");
        String authUserId = text(payload, "authUserId");
        if (authUserId == null) return;
        long id;
        try {
            id = Long.parseLong(authUserId);
        } catch (NumberFormatException malformed) {
            return;
        }
        User user = users.findById(id).orElse(null);
        if (user == null) return;

        boolean changed = false;
        String countryCode = text(payload, "countryCode");
        if (countryCode != null && !countryCode.equals(user.getCountryCode())) {
            user.setCountryCode(countryCode);
            changed = true;
        }
        String cityId = text(payload, "cityId");
        if (cityId != null) {
            try {
                UUID city = UUID.fromString(cityId);
                if (!city.equals(user.getCityId())) {
                    user.setCityId(city);
                    changed = true;
                }
            } catch (IllegalArgumentException ignored) {
                // Un identifiant de ville illisible ne doit pas faire echouer le lot.
            }
        }
        if (!changed) return;
        users.save(user);
        // Le pays n'est pas une donnee personnelle au sens de ce lot : il est deja
        // dans les journaux de la configuration pays. L'identifiant de ville, lui,
        // n'est pas journalise.
        log.info("event=AUTH_COUNTRY_SYNCED authUserId={} countryCode={}", id, user.getCountryCode());
    }

    private static String text(JsonNode node, String field) {
        JsonNode value = node == null ? null : node.get(field);
        if (value == null || value.isNull()) return null;
        String text = value.asText();
        return text == null || text.isBlank() ? null : text;
    }
}
