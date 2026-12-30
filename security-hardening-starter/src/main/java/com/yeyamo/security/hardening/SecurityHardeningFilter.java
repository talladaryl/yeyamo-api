package com.yeyamo.security.hardening;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.util.HexFormat;
import java.util.Locale;
import java.util.Set;
import java.util.UUID;
import java.util.regex.Pattern;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.slf4j.MDC;
import org.springframework.http.MediaType;
import org.springframework.web.filter.OncePerRequestFilter;

import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;

public final class SecurityHardeningFilter extends OncePerRequestFilter {
    private static final Logger LOGGER = LoggerFactory.getLogger(SecurityHardeningFilter.class);
    private static final Pattern CORRELATION_ID = Pattern.compile("[A-Za-z0-9._:-]{1,100}");
    private static final Pattern ENCODED_TRAVERSAL = Pattern.compile("(?i)(%2e|%2f|%5c|\\\\|(?:^|/)\\.\\.(?:/|$))");
    private static final Pattern CONTROL_CHARACTERS = Pattern.compile("[\\x00-\\x1f\\x7f]");
    private static final Set<String> BODY_METHODS = Set.of("POST", "PUT", "PATCH");
    private final HardeningProperties properties;
    private final InMemoryRateLimiter limiter;

    public SecurityHardeningFilter(HardeningProperties properties) {
        this.properties = properties;
        this.limiter = new InMemoryRateLimiter(properties.getMaxTrackedClients());
    }

    @Override
    protected void doFilterInternal(HttpServletRequest request, HttpServletResponse response, FilterChain chain)
            throws ServletException, IOException {
        String correlationId = correlationId(request);
        long startedAt = System.nanoTime();
        MDC.put("correlationId", correlationId);
        response.setHeader("X-Correlation-Id", correlationId);
        addSecurityHeaders(request, response);
        // G0.6 c. Retenu pour que le journal dise le statut REELLEMENT envoye.
        Throwable escaped = null;
        try {
            String rejection = validateRequest(request);
            if (rejection != null) {
                reject(request, response, HttpServletResponse.SC_BAD_REQUEST, "INVALID_REQUEST", rejection);
                return;
            }
            String origin = request.getHeader("Origin");
            if (origin != null && !allowedOrigin(origin) && !sameOriginWebSocketHandshake(request, origin)) {
                reject(request, response, HttpServletResponse.SC_FORBIDDEN, "ORIGIN_NOT_ALLOWED", "Origin is not allowed");
                return;
            }
            if (origin != null) {
                addCorsHeaders(response, origin);
            }
            if ("OPTIONS".equals(request.getMethod())) {
                response.setStatus(HttpServletResponse.SC_NO_CONTENT);
                return;
            }
            boolean authentication = isAuthenticationEndpoint(request.getRequestURI());
            int limit = authentication ? properties.getAuthenticationRequestsPerMinute() : properties.getRequestsPerMinute();
            int burst = authentication ? properties.getAuthenticationBurstCapacity() : properties.getBurstCapacity();
            String key = clientFingerprint(request) + ':' + (authentication ? "authentication" : "api");
            if (!limiter.tryAcquire(key, limit, burst)) {
                response.setHeader("Retry-After", "60");
                reject(request, response, 429, "RATE_LIMITED", "Too many requests");
                return;
            }
            chain.doFilter(request, response);
        } catch (IOException | ServletException | RuntimeException | Error failure) {
            /*
             * G0.6 b. Deux exceptions de persistance ne sont PAS des pannes : ce
             * sont des conflits, et le client doit les lire comme tels.
             *
             * <p>Elles sont traitees ICI, dans le filtre, et non dans un
             * `@RestControllerAdvice` du starter. La raison est l'ordre : un
             * service qui declare deja son propre gestionnaire pour ces types --
             * auth-service rend `DATA_CONFLICT`, interaction-service a le sien --
             * doit garder le sien. Deux `@RestControllerAdvice` sans `@Order`
             * explicite se departagent de facon non deterministe. Ici la question
             * ne se pose pas : si un gestionnaire de service les traite, elles
             * n'arrivent jamais jusqu'au filtre.</p>
             */
            String conflict = conflictCodeFor(failure);
            if (conflict != null && !response.isCommitted()) {
                reject(request, response, HttpServletResponse.SC_CONFLICT, conflict,
                        "CONCURRENT_UPDATE".equals(conflict)
                                ? "Cette donnee vient d'etre modifiee, reessayez"
                                : "Cette donnee existe deja");
                return;
            }
            /*
             * G0.6 a. Tout le reste est journalise en ERREUR, ici, avec son type,
             * sa pile et le correlationId. C'est le filet de securite des 25
             * services dont le gestionnaire global ne declare aucun
             * `@ExceptionHandler(Exception.class)` : leur exception remontait a la
             * servlet sans qu'une seule ligne ne soit ecrite.
             *
             * <p>Ni le corps de la requete, ni un en-tete, ni un parametre : le
             * chemin est deja assaini par `safePath`, et rien d'autre n'est lu.</p>
             */
            escaped = failure;
            LOGGER.error("http_request_failed method={} path={} exception={} correlationId={}",
                    request.getMethod(), safePath(request.getRequestURI()),
                    failure.getClass().getName(), correlationId, failure);
            throw failure;
        } finally {
            long durationMs = java.time.Duration.ofNanos(System.nanoTime() - startedAt).toMillis();
            String path = safePath(request.getRequestURI());
            /*
             * G0.6 c. Le statut REELLEMENT envoye, meme quand l'exception remonte.
             *
             * <p><strong>Le defaut.</strong> Ce bloc lisait `response.getStatus()`.
             * Quand `chain.doFilter` leve, le `finally` s'execute AVANT que le
             * conteneur ait pose le 500 : le statut vaut encore 200, sa valeur par
             * defaut. Le journal ecrivait donc `status=200` alors que le client
             * recevait 500. C'est exactement ce que montre la trace de
             * ticket-service du 30/12, et c'est ce qui a fait croire douze fois que
             * la commande etait passee.</p>
             */
            int status = escaped != null && response.getStatus() < 400
                    ? HttpServletResponse.SC_INTERNAL_SERVER_ERROR
                    : response.getStatus();
            if (isDiscoveryHeartbeat(request.getRequestURI()) && status < 400) {
                LOGGER.debug("http_request_completed method={} path={} status={} durationMs={} correlationId={}",
                        request.getMethod(), path, status, durationMs, correlationId);
            } else {
                LOGGER.info("http_request_completed method={} path={} status={} durationMs={} correlationId={}",
                        request.getMethod(), path, status, durationMs, correlationId);
            }
            MDC.remove("correlationId");
        }
    }

    /**
     * Le code metier du conflit, ou {@code null} si ce n'en est pas un (G0.6 b).
     *
     * <p><strong>Compare par NOM DE CLASSE, et non par {@code instanceof}.</strong>
     * {@code ObjectOptimisticLockingFailureException} vit dans {@code spring-orm},
     * {@code DataIntegrityViolationException} dans {@code spring-tx} : le starter
     * ne depend d'aucun des deux, et il est porte par des services sans JPA. Un
     * {@code instanceof} y leverait {@code NoClassDefFoundError}. Aucune
     * dependance nouvelle n'est donc ajoutee.</p>
     *
     * <p>La chaine des causes est remontee : Hibernate enveloppe, Spring
     * enveloppe, et la servlet enveloppe encore.</p>
     */
    private static String conflictCodeFor(Throwable failure) {
        for (Throwable cause = failure; cause != null && cause != cause.getCause(); cause = cause.getCause()) {
            for (Class<?> type = cause.getClass(); type != null; type = type.getSuperclass()) {
                String name = type.getName();
                if ("org.springframework.orm.ObjectOptimisticLockingFailureException".equals(name)
                        || "org.springframework.dao.OptimisticLockingFailureException".equals(name)) {
                    return "CONCURRENT_UPDATE";
                }
                if ("org.springframework.dao.DataIntegrityViolationException".equals(name)) {
                    return "RESOURCE_CONFLICT";
                }
            }
        }
        return null;
    }

    private String validateRequest(HttpServletRequest request) {
        String uri = request.getRequestURI();
        String query = request.getQueryString();
        if (uri == null || uri.length() > properties.getMaxUriLength()) {
            return "URI is too long";
        }
        if (query != null && query.length() > properties.getMaxQueryLength()) {
            return "Query string is too long";
        }
        if (CONTROL_CHARACTERS.matcher(uri).find() || (query != null && CONTROL_CHARACTERS.matcher(query).find())) {
            return "Control characters are not allowed";
        }
        if (ENCODED_TRAVERSAL.matcher(uri).find()) {
            return "Path traversal sequence detected";
        }
        if (!properties.getAllowedMethods().contains(request.getMethod())) {
            return "HTTP method is not allowed";
        }
        if (BODY_METHODS.contains(request.getMethod()) && request.getContentLengthLong() != 0) {
            String contentType = request.getContentType();
            if (contentType != null && !contentType.startsWith(MediaType.APPLICATION_JSON_VALUE)
                    && !contentType.startsWith(MediaType.MULTIPART_FORM_DATA_VALUE)
                    && !contentType.startsWith(MediaType.APPLICATION_FORM_URLENCODED_VALUE)) {
                return "Unsupported content type";
            }
        }
        return null;
    }

    private void addSecurityHeaders(HttpServletRequest request, HttpServletResponse response) {
        response.setHeader("X-Content-Type-Options", "nosniff");
        response.setHeader("X-Frame-Options", "DENY");
        if (isApiDocumentation(request.getRequestURI())) {
            response.setHeader("Content-Security-Policy", "default-src 'self'; script-src 'self'; style-src 'self' 'unsafe-inline'; img-src 'self' data:; frame-ancestors 'none'; base-uri 'none'; object-src 'none'");
        } else {
            response.setHeader("Content-Security-Policy", "default-src 'none'; frame-ancestors 'none'; base-uri 'none'; form-action 'self'; object-src 'none'");
        }
        response.setHeader("Referrer-Policy", "no-referrer");
        response.setHeader("Permissions-Policy", "camera=(), microphone=(), geolocation=(), payment=()");
        response.setHeader("Cross-Origin-Resource-Policy", "same-site");
        response.setHeader("X-Permitted-Cross-Domain-Policies", "none");
        if (isSecure(request)) {
            response.setHeader("Strict-Transport-Security", "max-age=31536000; includeSubDomains");
        }
        if (isSensitivePath(request.getRequestURI())) {
            response.setHeader("Cache-Control", "no-store, max-age=0");
            response.setHeader("Pragma", "no-cache");
        }
    }

    private boolean isSecure(HttpServletRequest request) {
        if (request.isSecure()) {
            return true;
        }
        return properties.isTrustForwardedProto()
                && "https".equalsIgnoreCase(request.getHeader("X-Forwarded-Proto"));
    }

    private boolean allowedOrigin(String origin) {
        return properties.getAllowedOrigins().stream().anyMatch(origin::equals);
    }

    /**
     * La poignee de main d'une connexion temps reel, depuis NOTRE PROPRE origine
     * (T2-A 8.2).
     *
     * <p><strong>Le defaut corrige.</strong> {@code GET /ws/messaging} etait
     * refuse en continu : {@code security_request_rejected
     * code=ORIGIN_NOT_ALLOWED}. React Native ne permet pas d'omettre l'en-tete
     * {@code Origin} sur une WebSocket : son module le CALCULE a partir de
     * l'URL -- {@code wss://api.exemple} devient {@code https://api.exemple} --
     * et l'envoie systematiquement, sur Android comme sur iOS, en Expo Go comme
     * en build natif. Le telephone annoncait donc l'origine de l'API elle-meme,
     * que {@code yeyamo.security.allowed-origins} ne contient pas : cette liste
     * sert aux origines de NAVIGATEUR, c'est-a-dire a la console
     * d'administration.</p>
     *
     * <p><strong>Pourquoi c'est sur.</strong> La regle n'accepte qu'une origine
     * STRICTEMENT EGALE a celle de la requete elle-meme, et seulement sur une
     * poignee de main WebSocket, et seulement sur un chemin inscrit dans
     * {@code yeyamo.security.websocket-paths}. Un site tiers envoie sa propre
     * origine et reste refuse -- c'est tout l'objet du controle. Une page servie
     * depuis notre propre domaine serait acceptee, mais l'API ne sert aucune
     * page HTML, et surtout la connexion ne prouve rien par elle-meme :
     * l'authentification se fait a la trame STOMP {@code CONNECT}, avec un jeton
     * porteur, et jamais avec un cookie -- donc rien ici n'est exploitable par
     * une requete inter-site.</p>
     *
     * <p>Aucun autre chemin, aucune autre methode, aucun autre service n'est
     * touche : la liste par defaut ne contient que {@code /ws/messaging}, et
     * c'est la passerelle seule qui sert ce chemin.</p>
     */
    private boolean sameOriginWebSocketHandshake(HttpServletRequest request, String origin) {
        if (!"websocket".equalsIgnoreCase(request.getHeader("Upgrade"))) {
            return false;
        }
        String uri = request.getRequestURI();
        if (uri == null || !properties.getWebsocketPaths().contains(uri)) {
            return false;
        }
        String self = selfOrigin(request);
        return self != null && self.equalsIgnoreCase(origin);
    }

    /**
     * L'origine de la requete elle-meme, telle que le client l'a composee.
     *
     * <p>Derriere le proxy de Dokploy, l'hote public arrive dans
     * {@code X-Forwarded-Host} et le protocole dans {@code X-Forwarded-Proto} --
     * le meme en-tete que {@link #isSecure} consulte deja, et sous la meme
     * condition {@code trustForwardedProto} : on ne fait confiance a ces
     * en-tetes que lorsque la configuration le dit.</p>
     */
    private String selfOrigin(HttpServletRequest request) {
        String host = null;
        if (properties.isTrustForwardedProto()) {
            host = firstHeaderValue(request.getHeader("X-Forwarded-Host"));
        }
        if (host == null) {
            host = firstHeaderValue(request.getHeader("Host"));
        }
        if (host == null) {
            return null;
        }
        return (isSecure(request) ? "https://" : "http://") + host;
    }

    /** Le premier element d'un en-tete qui peut en porter plusieurs, separes par une virgule. */
    private String firstHeaderValue(String value) {
        if (value == null) {
            return null;
        }
        String first = value.split(",")[0].trim();
        return first.isEmpty() ? null : first;
    }

    private void addCorsHeaders(HttpServletResponse response, String origin) {
        response.setHeader("Access-Control-Allow-Origin", origin);
        response.setHeader("Vary", "Origin");
        response.setHeader("Access-Control-Allow-Methods", String.join(",", properties.getAllowedMethods()));
        response.setHeader("Access-Control-Allow-Headers", String.join(",", properties.getAllowedHeaders()));
        response.setHeader("Access-Control-Expose-Headers", "X-Correlation-Id,Retry-After,Location,ETag");
        response.setHeader("Access-Control-Max-Age", "600");
        if (properties.isAllowCredentials()) {
            response.setHeader("Access-Control-Allow-Credentials", "true");
        }
    }

    private String correlationId(HttpServletRequest request) {
        String value = request.getHeader("X-Correlation-Id");
        return value != null && CORRELATION_ID.matcher(value).matches() ? value : UUID.randomUUID().toString();
    }

    private String clientFingerprint(HttpServletRequest request) {
        String address = request.getRemoteAddr() == null ? "unknown" : request.getRemoteAddr();
        try {
            byte[] digest = MessageDigest.getInstance("SHA-256").digest(address.getBytes(StandardCharsets.UTF_8));
            return HexFormat.of().formatHex(digest, 0, 8);
        } catch (Exception ignored) {
            return "unknown";
        }
    }

    private boolean isAuthenticationEndpoint(String uri) {
        String value = uri == null ? "" : uri.toLowerCase(Locale.ROOT);
        return value.contains("/auth/login") || value.contains("/auth/refresh")
                || value.contains("/password/") || value.contains("/verification/")
                || value.contains("/oauth/");
    }

    private boolean isSensitivePath(String uri) {
        String value = uri == null ? "" : uri.toLowerCase(Locale.ROOT);
        return value.contains("/auth/") || value.contains("/payment") || value.contains("/admin/");
    }

    /**
     * Un signal de vie du registre de services.
     *
     * <p>registry-service recoit environ 200 requetes {@code /eureka/**} par minute,
     * presque toutes des renouvellements de bail et des {@code GET /eureka/apps/delta}.
     * Une ligne de journal par signal n'apprend rien et noie le reste, donc ces
     * requetes passent en DEBUG -- mais seulement quand elles reussissent : un statut
     * 400 ou plus reste en INFO, pour qu'une panne du registre reste visible.</p>
     */
    private boolean isDiscoveryHeartbeat(String uri) {
        String value = uri == null ? "" : uri.toLowerCase(Locale.ROOT);
        return value.startsWith("/eureka/");
    }

    private boolean isApiDocumentation(String uri) {
        String value = uri == null ? "" : uri.toLowerCase(Locale.ROOT);
        return value.contains("/swagger-ui") || value.contains("/v3/api-docs");
    }

    private void reject(HttpServletRequest request, HttpServletResponse response, int status,
            String code, String message) throws IOException {
        LOGGER.warn("security_request_rejected code={} method={} path={} client={}", code,
                request.getMethod(), safePath(request.getRequestURI()), clientFingerprint(request));
        response.setStatus(status);
        response.setCharacterEncoding(StandardCharsets.UTF_8.name());
        response.setContentType(MediaType.APPLICATION_JSON_VALUE);
        response.getWriter().write("{\"timestamp\":\"" + java.time.Instant.now() + "\",\"status\":" + status
                + ",\"code\":\"" + code + "\",\"message\":\"" + message
                + "\",\"correlationId\":\"" + MDC.get("correlationId") + "\",\"errors\":[]}");
    }

    private String safePath(String value) {
        if (value == null) {
            return "unknown";
        }
        return CONTROL_CHARACTERS.matcher(value).replaceAll("_").substring(0, Math.min(value.length(), 200));
    }
}
