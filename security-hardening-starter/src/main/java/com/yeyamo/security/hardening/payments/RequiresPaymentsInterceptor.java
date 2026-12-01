package com.yeyamo.security.hardening.payments;

import java.io.IOException;
import java.time.Instant;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.core.annotation.AnnotatedElementUtils;
import org.springframework.http.MediaType;
import org.springframework.web.method.HandlerMethod;
import org.springframework.web.servlet.HandlerInterceptor;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.datatype.jsr310.JavaTimeModule;
import com.yeyamo.security.hardening.ErrorResponse;

import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;

/**
 * Refuse les routes annotees {@link RequiresPayments} quand les paiements sont fermes.
 *
 * <p>Un {@code HandlerInterceptor} et non un filtre : un filtre ne sait pas quelle methode
 * de controleur va traiter la requete, il ne voit qu'un chemin. L'intercepteur recoit le
 * {@link HandlerMethod} deja resolu, donc il lit l'annotation <strong>sur la route
 * elle-meme</strong>. C'est ce qui permet la regle « route par route » sans jamais deviner a
 * partir d'un motif d'URL.</p>
 *
 * <p><strong>Une route sans l'annotation passe toujours.</strong> C'est le premier
 * {@code return true} de {@link #preHandle}, et c'est l'invariant que teste
 * {@code RequiresPaymentsInterceptorTests}. Le pire defaut possible de ce mecanisme est donc
 * un oubli d'annotation — un paiement qui passe, ce qui se voit — et jamais une route fermee
 * par surprise.</p>
 *
 * <p>Pas d'AOP : cela aurait demande {@code spring-boot-starter-aop} aux 35 modules qui
 * dependent de ce starter, pour un besoin que Spring MVC couvre deja.</p>
 */
public class RequiresPaymentsInterceptor implements HandlerInterceptor {

    private static final Logger log = LoggerFactory.getLogger(RequiresPaymentsInterceptor.class);

    private final boolean paymentsEnabled;
    private final ObjectMapper objectMapper;

    public RequiresPaymentsInterceptor(boolean paymentsEnabled, ObjectMapper objectMapper) {
        this.paymentsEnabled = paymentsEnabled;
        this.objectMapper = usableFor(objectMapper);
        if (!paymentsEnabled) {
            log.info("event=PAYMENTS_DISABLED_GUARD_ACTIVE reason=yeyamo.payments.enabled=false");
        }
    }

    /** Un exemplaire quelconque, serialise une fois au demarrage pour verifier le mapper. */
    private static final ErrorResponse PROBE =
            ErrorResponse.of("PROBE", "probe", null);

    /**
     * Un mapper dont on a <strong>verifie</strong> qu'il sait ecrire {@link ErrorResponse},
     * dont le champ {@code timestamp} est un {@link Instant}.
     *
     * <p>Ce n'est pas une precaution theorique. Un {@code new ObjectMapper()} nu echoue sur
     * {@code Instant} : « Java 8 date/time type not supported by default ». L'echec se
     * produirait <em>pendant l'ecriture de la reponse d'erreur</em> : le client recevrait un
     * 500 la ou le garde avait decide un 409 — l'inverse exact de ce qu'on cherche. Le test
     * de ce garde l'a reproduit, et c'est pour cela qu'il conserve un mapper nu.</p>
     *
     * <p>La verification est une <strong>serialisation d'essai</strong>, pas un
     * {@code canSerialize(Instant.class)} : celui-ci repond « oui » pour un mapper nu — il
     * trouve bien un serialiseur — alors que l'ecriture echoue ensuite sur
     * {@code REQUIRE_HANDLERS_FOR_JAVA8_TIMES}. Une question approximative donne une
     * reponse fausse ; l'essai, lui, tranche. Il a lieu une fois, au demarrage.</p>
     *
     * <p>Le mapper de l'application est prefere quand il passe l'essai : il porte sa
     * configuration (nommage, formats). Sinon on retombe sur un mapper minimal mais complet,
     * comme {@code InternalServiceTokenFilter} le fait deja.</p>
     */
    private static ObjectMapper usableFor(ObjectMapper candidate) {
        if (candidate != null) {
            try {
                candidate.writeValueAsString(PROBE);
                return candidate;
            } catch (RuntimeException | Error probeFailed) {
                log.warn("event=PAYMENTS_GUARD_OBJECTMAPPER_REPLACED reason={}",
                        probeFailed.getClass().getSimpleName());
            } catch (Exception probeFailed) {
                log.warn("event=PAYMENTS_GUARD_OBJECTMAPPER_REPLACED reason={}",
                        probeFailed.getClass().getSimpleName());
            }
        }
        ObjectMapper fallback = new ObjectMapper();
        fallback.registerModule(new JavaTimeModule());
        return fallback;
    }

    @Override
    public boolean preHandle(HttpServletRequest request, HttpServletResponse response, Object handler)
            throws IOException {

        // Les paiements sont ouverts : l'intercepteur ne fait rien du tout, pour aucune
        // route. Aucune annotation n'est meme lue.
        if (paymentsEnabled) {
            return true;
        }

        // Pas une methode de controleur : ressource statique, erreur, redirection.
        if (!(handler instanceof HandlerMethod handlerMethod)) {
            return true;
        }

        PaymentFeature feature = featureOf(handlerMethod);

        // LA route n'est pas annotee. Elle passe, sans condition : c'est l'invariant du
        // mecanisme. Lecture d'une commande passee, historique d'un partenaire, etat d'une
        // reservation -- rien de tout cela n'encaisse, et fermer le paiement ne doit pas
        // effacer le passe.
        if (feature == null) {
            return true;
        }

        return refuse(request, response, feature);
    }

    /** L'annotation de la methode l'emporte sur celle de la classe. */
    private static PaymentFeature featureOf(HandlerMethod handlerMethod) {
        RequiresPayments onMethod = AnnotatedElementUtils.findMergedAnnotation(
                handlerMethod.getMethod(), RequiresPayments.class);
        if (onMethod != null) {
            return onMethod.value();
        }
        RequiresPayments onType = AnnotatedElementUtils.findMergedAnnotation(
                handlerMethod.getBeanType(), RequiresPayments.class);
        return onType != null ? onType.value() : null;
    }

    private boolean refuse(HttpServletRequest request, HttpServletResponse response, PaymentFeature feature)
            throws IOException {

        String correlationId = request.getHeader("X-Correlation-ID");

        // Le chemin et la methode, jamais le corps : une requete de paiement porte un
        // numero de telephone. Le corps complet n'a rien a faire dans un journal.
        log.info("event=PAYMENT_ROUTE_REFUSED feature={} code={} method={} path={} correlationId={}",
                feature.name(), feature.code(), request.getMethod(), request.getRequestURI(),
                correlationId == null ? "" : correlationId);

        response.setStatus(feature.status().value());
        response.setContentType(MediaType.APPLICATION_JSON_VALUE);
        response.setCharacterEncoding("UTF-8");
        objectMapper.writeValue(
                response.getWriter(),
                ErrorResponse.of(feature.code(), feature.message(), correlationId));
        return false;
    }
}
