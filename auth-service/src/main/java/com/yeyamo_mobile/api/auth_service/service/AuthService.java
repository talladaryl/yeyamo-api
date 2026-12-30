package com.yeyamo_mobile.api.auth_service.service;

import java.time.Instant;
import java.time.ZoneId;
import java.util.List;
import java.util.Set;
import java.util.stream.Collectors;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.HttpStatus;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.security.authentication.AuthenticationManager;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.AuthenticationException;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import com.yeyamo_mobile.api.auth_service.dto.AuthResponse;
import com.yeyamo_mobile.api.auth_service.dto.ChangePasswordRequest;
import com.yeyamo_mobile.api.auth_service.dto.DeactivateAccountRequest;
import com.yeyamo_mobile.api.auth_service.dto.EmailRequest;
import com.yeyamo_mobile.api.auth_service.dto.EmailVerificationResponse;
import com.yeyamo_mobile.api.auth_service.dto.LoginRequest;
import com.yeyamo_mobile.api.auth_service.dto.OAuthLoginRequest;
import com.yeyamo_mobile.api.auth_service.dto.OtpVerificationRequest;
import com.yeyamo_mobile.api.auth_service.dto.PasswordResetRequest;
import com.yeyamo_mobile.api.auth_service.dto.RefreshTokenRequest;
import com.yeyamo_mobile.api.auth_service.dto.RegisterRequest;
import com.yeyamo_mobile.api.auth_service.dto.Timestamps;
import com.yeyamo_mobile.api.auth_service.dto.SessionResponse;
import com.yeyamo_mobile.api.auth_service.dto.UserResponse;
import com.yeyamo_mobile.api.auth_service.enums.LabelRole;
import com.yeyamo_mobile.api.auth_service.enums.Roles;
import com.yeyamo_mobile.api.auth_service.enums.UserStatus;
import com.yeyamo_mobile.api.auth_service.enums.AccountType;
import com.yeyamo_mobile.api.auth_service.exception.ApiException;
import com.yeyamo_mobile.api.auth_service.event.AuthEventOutbox;
import com.yeyamo_mobile.api.auth_service.models.OAuthAccount;
import com.yeyamo_mobile.api.auth_service.models.Role;
import com.yeyamo_mobile.api.auth_service.models.User;
import com.yeyamo_mobile.api.auth_service.repository.OAuthAccountRepository;
import com.yeyamo_mobile.api.auth_service.repository.RoleRepository;
import com.yeyamo_mobile.api.auth_service.repository.UserRepository;
import com.yeyamo_mobile.api.auth_service.security.JwtService;
import com.yeyamo_mobile.api.auth_service.security.RoleAuthorities;
import com.yeyamo_mobile.api.auth_service.security.AntiBotAction;
import com.yeyamo_mobile.api.auth_service.security.AntiBotVerifier;
import com.yeyamo_mobile.api.auth_service.security.SessionEligibilityPolicy;
import com.yeyamo_mobile.api.auth_service.service.OAuthTokenVerifier.OAuthUserInfo;

@Service
public class AuthService {

    private static final Logger log = LoggerFactory.getLogger(AuthService.class);

    private final UserRepository userRepository;
    private final OAuthAccountRepository oAuthAccountRepository;
    private final RoleRepository roleRepository;
    private final PasswordEncoder passwordEncoder;
    private final AuthenticationManager authenticationManager;
    private final JwtService jwtService;
    private final RefreshTokenService refreshTokenService;
    private final OAuthTokenVerifier oAuthTokenVerifier;
    private final OtpService otpService;
    private final EmailService emailService;
    private final LoginAttemptService loginAttemptService;
    private final AuthEventOutbox eventOutbox;
    private final AntiBotVerifier antiBotVerifier;
    private final CountryValidationService countryValidationService;

    @Value("${yeyamo.auth.allow-coming-soon-registration:false}")
    private boolean allowComingSoonRegistration;

    /**
     * L'indicatif des numeros ENREGISTRES AVANT la regle E.164 (G2, point 3).
     *
     * <p><strong>Pourquoi cette propriete existe.</strong> Le motif
     * {@code \+[1-9]\d{1,14}} est exige depuis le 13/08/2026 (commit
     * {@code c083a8a9}) : aucun numero local ne peut plus etre ECRIT. Mais les
     * comptes crees avant cette date peuvent porter un numero local, et G1 a
     * change la donne pour eux : le mobile envoie desormais la forme
     * internationale, donc {@code findByPhone("+237655123456")} ne trouve plus la
     * ligne stockee « 655123456 ». La connexion par numero de ces comptes-la est
     * donc cassee par une correction que j'ai faite.</p>
     *
     * <p><strong>Vide par defaut, donc inactive.</strong> Tant que la variable
     * n'est pas posee, le comportement est exactement celui d'aujourd'hui. Une
     * fois les chiffres connus, elle s'active, et elle se retire quand la base est
     * normalisee.</p>
     *
     * <p><strong>Pourquoi pas une heuristique.</strong> Deviner la longueur de
     * l'indicatif en essayant les prefixes de un a quatre chiffres marcherait,
     * mais ferait chercher des valeurs qui peuvent appartenir a un AUTRE compte.
     * Une correspondance fausse n'ouvrirait pas la session -- le mot de passe est
     * verifie sur la ligne trouvee -- mais produirait un echec incomprehensible.
     * Un indicatif declare ne devine rien.</p>
     */
    @Value("${yeyamo.auth.legacy-phone-calling-code:}")
    private String legacyPhoneCallingCode;

    /**
     * Le service de suppression, injecte par mutateur.
     *
     * <p>Pas par constructeur : les quatorze parametres existants sont fournis
     * positionnellement par les tests de ce service, et en ajouter un quinzieme
     * les casserait tous sans rien apporter. La dependance est a sens unique,
     * AccountDeletionService n'appelle pas AuthService.</p>
     *
     * <p>{@code required = true} : si le bean manque, le contexte Spring refuse
     * de demarrer. C'est voulu — un compte en attente de suppression obtiendrait
     * sinon une session normale, et la desactivation serait silencieusement
     * inoperante.</p>
     */
    private AccountDeletionService accountDeletion;

    @org.springframework.beans.factory.annotation.Autowired(required = true)
    public void setAccountDeletion(AccountDeletionService accountDeletion) {
        this.accountDeletion = accountDeletion;
    }

    /**
     * Le service de suppression, ou un echec bruyant.
     *
     * <p>Jamais de repli silencieux : un AuthService construit sans ce service
     * doit echouer a l'endroit exact ou la reactivation devait etre proposee,
     * plutot que de delivrer une session a un compte desactive.</p>
     */
    private AccountDeletionService accountDeletion() {
        return java.util.Objects.requireNonNull(accountDeletion,
                "AccountDeletionService est absent : un compte en attente de suppression "
                        + "obtiendrait une session normale. Verifiez l'injection de AuthService.");
    }

    public AuthService(
            UserRepository userRepository,
            OAuthAccountRepository oAuthAccountRepository,
            RoleRepository roleRepository,
            PasswordEncoder passwordEncoder,
            AuthenticationManager authenticationManager,
            JwtService jwtService,
            RefreshTokenService refreshTokenService,
            OAuthTokenVerifier oAuthTokenVerifier,
            OtpService otpService,
            EmailService emailService,
            LoginAttemptService loginAttemptService,
            AuthEventOutbox eventOutbox,
            AntiBotVerifier antiBotVerifier
    ) {
        this(userRepository, oAuthAccountRepository, roleRepository, passwordEncoder, authenticationManager,
                jwtService, refreshTokenService, oAuthTokenVerifier, otpService, emailService,
                loginAttemptService, eventOutbox, antiBotVerifier, null);
    }

    @org.springframework.beans.factory.annotation.Autowired
    public AuthService(
            UserRepository userRepository,
            OAuthAccountRepository oAuthAccountRepository,
            RoleRepository roleRepository,
            PasswordEncoder passwordEncoder,
            AuthenticationManager authenticationManager,
            JwtService jwtService,
            RefreshTokenService refreshTokenService,
            OAuthTokenVerifier oAuthTokenVerifier,
            OtpService otpService,
            EmailService emailService,
            LoginAttemptService loginAttemptService,
            AuthEventOutbox eventOutbox,
            AntiBotVerifier antiBotVerifier,
            CountryValidationService countryValidationService
    ) {
        this.userRepository = userRepository;
        this.oAuthAccountRepository = oAuthAccountRepository;
        this.roleRepository = roleRepository;
        this.passwordEncoder = passwordEncoder;
        this.authenticationManager = authenticationManager;
        this.jwtService = jwtService;
        this.refreshTokenService = refreshTokenService;
        this.oAuthTokenVerifier = oAuthTokenVerifier;
        this.otpService = otpService;
        this.emailService = emailService;
        this.loginAttemptService = loginAttemptService;
        this.eventOutbox = eventOutbox;
        this.antiBotVerifier = antiBotVerifier;
        this.countryValidationService = countryValidationService;
    }

    @Transactional
    public AuthResponse register(RegisterRequest request) {
        validateRegisterRequest(request);
        antiBotVerifier.verify(request.turnstileToken(), AntiBotAction.REGISTER, null);

        // Validate country and registration eligibility
        CountryValidationService.CountryValidationResult country = 
                countryValidationService.validateRegistrationEligibility(request.countryCode(), allowComingSoonRegistration);

        // Validate city if provided
        if (request.cityId() != null) {
            countryValidationService.validateCity(request.countryCode(), request.cityId());
        }

        if (hasText(request.email()) && userRepository.existsByEmail(clean(request.email()))) {
            throw new ApiException("EMAIL_ALREADY_USED", "Cet email est déjà utilisé", HttpStatus.CONFLICT);
        }
        if (hasText(request.phone()) && userRepository.existsByPhone(clean(request.phone()))) {
            throw new ApiException("PHONE_ALREADY_USED", "Ce numéro de téléphone est déjà utilisé", HttpStatus.CONFLICT);
        }

        User user = new User();
        user.setEmail(clean(request.email()));
        user.setPhone(clean(request.phone()));
        user.setPasswordHash(passwordEncoder.encode(request.password()));
        user.setStatus(hasText(request.email()) ? UserStatus.PENDING : UserStatus.ACTIVE);
        user.setAccountType(request.accountType() == null ? AccountType.EXPLORER : request.accountType());
        user.getRoles().add(defaultUserRole());
        
        // Set geographic fields
        user.setCountryCode(request.countryCode());
        user.setCityId(request.cityId());
        user.setPreferredLanguageCode(
                hasText(request.preferredLanguageCode()) 
                        ? request.preferredLanguageCode() 
                        : country.defaultLanguageCode()
        );
        user.setTimezone(
                hasText(request.timezone()) 
                        ? request.timezone() 
                        : country.defaultTimezone()
        );

        User savedUser = userRepository.save(user);
        // Le nom affiche voyage dans la charge utile de user.created : c'est le
        // seul chemin par lequel user-service peut le connaitre.
        eventOutbox.userCreated(savedUser, DisplayNameRule.require(request.displayName()), null);
        if (hasText(savedUser.getEmail())) {
            sendEmailVerificationOtp(savedUser);
            return new AuthResponse(null, null, "Bearer", 0, toResponse(savedUser), true);
        }
        return tokensFor(savedUser);
    }

    @Transactional
    public AuthResponse login(LoginRequest request) {
        if (request == null || !hasText(request.identifier()) || !hasText(request.password())) {
            throw new ApiException("INVALID_CREDENTIALS", "Identifiant ou mot de passe invalide", HttpStatus.UNAUTHORIZED);
        }

        String identifier = clean(request.identifier());
        antiBotVerifier.verify(request.turnstileToken(), AntiBotAction.LOGIN, null);
        loginAttemptService.assertAllowed(identifier);
        User user = userRepository.findByEmail(identifier)
                .or(() -> userRepository.findByPhone(identifier))
                .or(() -> userRepository.findByPhone(internationalForm(identifier)))
                .or(() -> userRepository.findByPhone(legacyNationalForm(identifier)))
                .orElse(null);
        if (user == null) {
            loginAttemptService.failed(identifier);
            throw invalidCredentials();
        }

        // Un compte efface se comporte comme un compte inexistant : aucune
        // reponse ne doit laisser deviner qu'il a existe.
        if (user.getStatus() == UserStatus.DELETED) {
            loginAttemptService.failed(identifier);
            throw invalidCredentials();
        }

        // En attente de suppression : les identifiants sont verifies ici, car
        // authenticationManager refuserait le compte (UserPrincipal.isEnabled
        // exige ACTIVE) et rendrait INVALID_CREDENTIALS au lieu d'ouvrir la
        // reactivation.
        if (user.getStatus() == UserStatus.PENDING_DELETION) {
            if (user.getPasswordHash() == null
                    || !passwordEncoder.matches(request.password(), user.getPasswordHash())) {
                loginAttemptService.failed(identifier);
                throw invalidCredentials();
            }
            loginAttemptService.succeeded(identifier);
            throw accountDeletion().pendingDeletionFailure(user);
        }

        if (user.getStatus() == UserStatus.PENDING) {
            throw new ApiException("EMAIL_NOT_VERIFIED",
                    "Veuillez verifier votre email avant de vous connecter", HttpStatus.FORBIDDEN);
        }
        if (user.getStatus() == UserStatus.INACTIVE) {
            if (!passwordEncoder.matches(request.password(), user.getPasswordHash())) {
                loginAttemptService.failed(identifier);
                throw invalidCredentials();
            }
            if (SessionEligibilityPolicy.requiresVerifiedEmail(user)) {
                throw emailNotVerified();
            }
            user.setStatus(UserStatus.ACTIVE);
            userRepository.saveAndFlush(user);
        }

        try {
            /*
             * G2 point 3 — l'identifiant RESOLU, pas celui qui a ete tape.
             *
             * <p><strong>Le defaut que cela corrige, et il etait dans ma propre
             * correction.</strong> La recherche ci-dessus accepte trois formes
             * d'un numero : celle tapee, la forme internationale prefixee, et la
             * forme nationale des comptes d'avant la regle E.164. Mais
             * `authenticate` recevait l'identifiant TAPE, et Spring Security le
             * repasse a `CustomUserDetailsService`, qui ne connait que les deux
             * premieres recherches. Un compte retrouve par une forme de repli
             * passait donc tous les controles de statut, puis echouait ici en
             * `UsernameNotFoundException` -- et ressortait en
             * `INVALID_CREDENTIALS`. La connexion restait cassee.</p>
             *
             * <p>L'adresse ou le numero STOCKES, eux, sont resolvables par
             * definition : ce sont les valeurs que la recherche a trouvees.</p>
             */
            String resolved = hasText(user.getEmail()) ? user.getEmail() : user.getPhone();
            authenticationManager.authenticate(
                    new UsernamePasswordAuthenticationToken(resolved, request.password()));
        } catch (AuthenticationException failure) {
            loginAttemptService.failed(identifier);
            throw invalidCredentials();
        }

        loginAttemptService.succeeded(identifier);

        user.setLastLoginAt(Instant.now());
        userRepository.save(user);

        return tokensFor(user);
    }

    @Transactional
    public AuthResponse oauthLogin(String provider, OAuthLoginRequest request) {
        OAuthUserInfo userInfo = oAuthTokenVerifier.verify(provider, request == null ? null : request.idToken());

        User user = oAuthAccountRepository
                .findByProviderAndProviderUserId(userInfo.provider(), userInfo.providerUserId())
                .map(OAuthAccount::getUser)
                .orElseGet(() -> findOrCreateOAuthUser(userInfo,
                        request.accountType() == null ? AccountType.EXPLORER : request.accountType()));

        assertOAuthLoginAllowed(user);

        user.setLastLoginAt(Instant.now());
        userRepository.save(user);

        return tokensFor(user);
    }

    @Transactional
    public AuthResponse refresh(RefreshTokenRequest request) {
        if (request == null || !hasText(request.refreshToken())) {
            throw new ApiException("INVALID_REFRESH_TOKEN", "Refresh token requis", HttpStatus.UNAUTHORIZED);
        }

        RefreshTokenService.Rotation rotation = refreshTokenService.rotate(
                request.refreshToken(), this::assertSessionEligible);
        User user = rotation.user();
        String newRefreshToken = rotation.rawToken();
        String accessToken = jwtService.generateAccessToken(user);
        return new AuthResponse(accessToken, newRefreshToken, jwtService.accessTokenExpirationMs() / 1000, toResponse(user));
    }

    @Transactional
    public void logout(User user) {
        refreshTokenService.revokeAll(user);
    }

    @Transactional
    public void changePassword(User user, ChangePasswordRequest request, String correlationId) {
        if (user == null || request == null
                || !passwordEncoder.matches(request.currentPassword(), user.getPasswordHash())) {
            throw new ApiException("INVALID_CURRENT_PASSWORD", "Mot de passe actuel invalide", HttpStatus.BAD_REQUEST);
        }
        if (passwordEncoder.matches(request.newPassword(), user.getPasswordHash())) {
            throw new ApiException("PASSWORD_UNCHANGED",
                    "Le nouveau mot de passe doit être différent", HttpStatus.CONFLICT);
        }

        user.setPasswordHash(passwordEncoder.encode(request.newPassword()));
        userRepository.save(user);
        refreshTokenService.revokeAll(user);
        eventOutbox.passwordChanged(user, correlationId);
    }

    @Transactional
    public void deactivate(User user, DeactivateAccountRequest request) {
        if (user == null || request == null
                || !passwordEncoder.matches(request.currentPassword(), user.getPasswordHash())) {
            throw new ApiException("INVALID_CURRENT_PASSWORD",
                    "Mot de passe actuel invalide", HttpStatus.BAD_REQUEST);
        }
        user.setStatus(UserStatus.INACTIVE);
        userRepository.save(user);
        refreshTokenService.revokeAll(user);
    }

    @Transactional(readOnly = true)
    public List<SessionResponse> sessions(User user) {
        return refreshTokenService.sessions(user);
    }

    @Transactional
    public void revokeSession(User user, Long sessionId) {
        refreshTokenService.revoke(user, sessionId);
    }

    public UserResponse me(User user) {
        return toResponse(user);
    }

    public void requestEmailVerification(EmailRequest request) {
        antiBotVerifier.verify(request == null ? null : request.turnstileToken(), AntiBotAction.RESEND_OTP, null);
        User user = findUserByEmail(request == null ? null : request.email());
        if (user == null) {
            return;
        }
        if (user.getEmailVerifiedAt() != null) {
            return;
        }
        sendEmailVerificationOtp(user);
    }

    @Transactional
    public EmailVerificationResponse confirmEmailVerification(OtpVerificationRequest request) {
        User user = requireUserByEmail(request == null ? null : request.email());
        if (!hasText(request.otp())) {
            throw new ApiException("OTP_REQUIRED", "Code OTP requis", HttpStatus.BAD_REQUEST);
        }
        boolean wasPending = user.getStatus() == UserStatus.PENDING;
        boolean wasVerified = user.getEmailVerifiedAt() != null;
        otpService.verify("email-verification", user.getEmail(), request.otp());
        user.setEmailVerifiedAt(Instant.now());
        if (wasPending) {
            user.setStatus(UserStatus.ACTIVE);
        }
        userRepository.save(user);
        if (!wasVerified) {
            /*
             * H2 1.4. La preuve de l'adresse ne sortait d'ici par aucun
             * evenement : `user.created` part a l'inscription (`:204`), AVANT
             * l'envoi du code (`:205`), donc un service qui attend une adresse
             * prouvee ne pouvait jamais l'apprendre. L'invitation d'equipe de
             * T2-D 5.1 en depend.
             *
             * Sous `wasVerified` : une adresse deja prouvee qui repasse par un
             * code n'est pas une nouvelle preuve, et ne doit pas rejouer la
             * consommation d'une invitation.
             *
             * Dans la meme transaction que le `save` : l'evenement et l'etat
             * qu'il annonce tombent ou tiennent ensemble.
             */
            eventOutbox.emailVerified(user, null);
        }
        if (!wasPending) {
            return EmailVerificationResponse.confirmed(toResponse(user));
        }
        return EmailVerificationResponse.authenticated(tokensFor(user));
    }

    public void requestPasswordReset(EmailRequest request) {
        antiBotVerifier.verify(request == null ? null : request.turnstileToken(), AntiBotAction.FORGOT_PASSWORD, null);
        User user = findUserByEmail(request == null ? null : request.email());
        if (user == null) {
            return;
        }
        String otp = otpService.generate("password-reset", user.getEmail());
        emailService.sendPasswordResetOtp(user.getEmail(), otp, otpService.expirationMinutes());
    }

    @Transactional
    public void resetPassword(PasswordResetRequest request) {
        User user = requireUserByEmail(request == null ? null : request.email());
        if (!hasText(request.otp())) {
            throw new ApiException("OTP_REQUIRED", "Code OTP requis", HttpStatus.BAD_REQUEST);
        }
        if (!hasText(request.newPassword()) || request.newPassword().length() < 12) {
            throw new ApiException("WEAK_PASSWORD", "Le mot de passe doit contenir au moins 12 caracteres", HttpStatus.BAD_REQUEST);
        }

        otpService.verify("password-reset", user.getEmail(), request.otp());
        user.setPasswordHash(passwordEncoder.encode(request.newPassword()));
        refreshTokenService.revokeAll(user);
        userRepository.save(user);
        eventOutbox.passwordChanged(user, null);
    }

    private AuthResponse tokensFor(User user) {
        assertSessionEligible(user);
        String accessToken = jwtService.generateAccessToken(user);
        String refreshToken = refreshTokenService.create(user);
        return new AuthResponse(accessToken, refreshToken, jwtService.accessTokenExpirationMs() / 1000, toResponse(user));
    }

    private void assertSessionEligible(User user) {
        if (user == null) {
            throw new ApiException("ACCOUNT_DISABLED", "Ce compte ne peut pas ouvrir de session", HttpStatus.FORBIDDEN);
        }
        if (user.getStatus() == UserStatus.PENDING || SessionEligibilityPolicy.requiresVerifiedEmail(user)) {
            throw emailNotVerified();
        }
        if (user.getStatus() != UserStatus.ACTIVE) {
            throw new ApiException("ACCOUNT_DISABLED", "Ce compte ne peut pas ouvrir de session", HttpStatus.FORBIDDEN);
        }
    }

    private ApiException emailNotVerified() {
        return new ApiException("EMAIL_NOT_VERIFIED",
                "Veuillez verifier votre email avant d'ouvrir une session", HttpStatus.FORBIDDEN);
    }

    private UserResponse toResponse(User user) {
        Set<String> roles = user.getRoles().stream()
                .map(Role::getCode)
                .filter(java.util.Objects::nonNull)
                .map(Enum::name)
                .collect(Collectors.toSet());

        Set<Roles> roleCodes = user.getRoles().stream().map(Role::getCode)
                .filter(java.util.Objects::nonNull).collect(Collectors.toSet());
        return new UserResponse(user.getId(), user.getEmail(), user.getPhone(), user.getStatus(), roles,
                RoleAuthorities.permissions(roleCodes), RoleAuthorities.scopes(roleCodes),
                Timestamps.utc(user.getCreatedAt()), user.getEmailVerifiedAt(), user.getAccountType());
    }

    private Role defaultUserRole() {
        return roleRepository.findByCode(Roles.USER)
                .orElseGet(() -> roleRepository.save(new Role(null, Roles.USER, LabelRole.UTILISATEUR)));
    }

    private void sendEmailVerificationOtp(User user) {
        // The no-OTP constructor is retained for isolated service tests only.
        if (otpService == null || emailService == null) return;
        String otp = otpService.generate("email-verification", user.getEmail());
        emailService.sendEmailVerificationOtp(user.getEmail(), otp, otpService.expirationMinutes());
    }

    private User requireUserByEmail(String email) {
        if (!hasText(email)) {
            throw new ApiException("EMAIL_REQUIRED", "Email requis", HttpStatus.BAD_REQUEST);
        }
        return userRepository.findByEmail(clean(email))
                .orElseThrow(() -> new ApiException("USER_NOT_FOUND", "Utilisateur introuvable", HttpStatus.NOT_FOUND));
    }

    private User findUserByEmail(String email) {
        return hasText(email) ? userRepository.findByEmail(clean(email)).orElse(null) : null;
    }

    private ApiException invalidCredentials() {
        return new ApiException("INVALID_CREDENTIALS", "Identifiant ou mot de passe invalide", HttpStatus.UNAUTHORIZED);
    }

    private User findOrCreateOAuthUser(OAuthUserInfo userInfo, AccountType requestedAccountType) {
        if (hasText(userInfo.email()) && userRepository.existsByEmail(clean(userInfo.email()))) {
            throw new ApiException("OAUTH_ACCOUNT_CONFLICT",
                    "Un compte existe deja avec cet email. Connectez-vous puis liez le fournisseur depuis les parametres.",
                    HttpStatus.CONFLICT);
        }

        User user = new User();
        user.setEmail(clean(userInfo.email()));
        user.setPasswordHash(passwordEncoder.encode("oauth2:" + userInfo.provider() + ":" + userInfo.providerUserId()));
        user.setStatus(UserStatus.ACTIVE);
        user.setAccountType(requestedAccountType == null ? AccountType.EXPLORER : requestedAccountType);
        if (hasText(userInfo.email())) {
            user.setEmailVerifiedAt(Instant.now());
        }
        user.getRoles().add(defaultUserRole());
        user = userRepository.save(user);
        // Un fournisseur OAuth donne parfois un nom utilisable ; sinon
        // user-service posera son propre libelle neutre.
        eventOutbox.userCreated(user, DisplayNameRule.fromProviderClaim(userInfo.displayName()), null);

        OAuthAccount account = new OAuthAccount();
        account.setUser(user);
        account.setProvider(userInfo.provider());
        account.setProviderUserId(userInfo.providerUserId());
        oAuthAccountRepository.save(account);

        return user;
    }

    /**
     * Une session pour un compte deja authentifie par un autre chemin.
     *
     * <p>Utilisee par la reactivation, qui a verifie un jeton a usage unique au
     * lieu d'un mot de passe. Meme forme de reponse que la connexion : le mobile
     * suit ensuite exactement le meme chemin de succes.</p>
     */
    @Transactional
    public AuthResponse sessionFor(User user) {
        user.setLastLoginAt(Instant.now());
        userRepository.save(user);
        return tokensFor(user);
    }

    private void assertOAuthLoginAllowed(User user) {
        // Un compte efface se comporte comme un compte inexistant, meme par
        // Google : le jeton du fournisseur est valide, le compte n'existe plus.
        if (user.getStatus() == UserStatus.DELETED) {
            throw invalidCredentials();
        }
        // En attente de suppression : le fournisseur a deja prouve l'identite,
        // la reactivation est donc proposee directement.
        if (user.getStatus() == UserStatus.PENDING_DELETION) {
            throw accountDeletion().pendingDeletionFailure(user);
        }
        // BLOCKED et SUSPENDED n'etaient refuses ici par aucun test explicite :
        // ils tombaient en bout de chaine sur assertSessionEligible, qui rend
        // ACCOUNT_DISABLED (403), alors que le chemin par mot de passe rend
        // INVALID_CREDENTIALS (401) pour ces memes statuts -- UserPrincipal
        // .isAccountNonLocked() les rejette et le catch de la ligne 254 traduit
        // l'echec en invalidCredentials(). On aligne sur ce comportement : meme
        // code, meme statut, meme message.
        if (user.getStatus() == UserStatus.BLOCKED || user.getStatus() == UserStatus.SUSPENDED) {
            throw invalidCredentials();
        }
        if (user.getStatus() == UserStatus.BANNED || user.getStatus() == UserStatus.LOCKED) {
            throw new ApiException("ACCOUNT_DISABLED", "Ce compte ne peut pas se connecter", HttpStatus.FORBIDDEN);
        }
        if (user.getStatus() == UserStatus.PENDING || user.getStatus() == UserStatus.INACTIVE) {
            user.setStatus(UserStatus.ACTIVE);
        }
        if (hasText(user.getEmail()) && user.getEmailVerifiedAt() == null) {
            /*
             * H2 1.4. Chemin OAuth : le fournisseur a deja prouve l'adresse
             * (c'est la raison pour laquelle cette ligne existe), donc la preuve
             * doit sortir ici aussi -- sans quoi un compte Google cree avant ce
             * lot resterait indefiniment « non verifie » pour les consommateurs,
             * et son invitation d'equipe ne serait jamais honoree.
             */
            user.setEmailVerifiedAt(Instant.now());
            eventOutbox.emailVerified(user, null);
        }
    }

    /**
     * Les refus de validation de l'inscription, chacun journalise (G0.5).
     *
     * <p><strong>Ce qui manquait.</strong> La recette du 30/12 montre
     * {@code POST /auth/register status=400} en 7 a 99 ms, SANS aucune raison :
     * ces refus levaient leur {@code ApiException} et rien ne les ecrivait. Du
     * cote serveur, une inscription refusee etait donc indiscernable d'une
     * autre, et il a fallu comparer les deux charges utiles du mobile a la main
     * pour trouver l'ecart (le numero de telephone, qui ne passait pas en
     * E.164 depuis l'ecran partenaire).</p>
     *
     * <p><strong>Ce que la trace contient, et ce qu'elle ne contient pas.</strong>
     * Le NOM du champ en faute et le CODE du refus. Jamais la valeur : ni
     * l'adresse, ni le numero, ni le mot de passe, ni le nom affiche. La regle
     * des journaux est absolue, et un refus de validation est precisement
     * l'endroit ou il serait tentant d'y deroger.</p>
     */
    private void validateRegisterRequest(RegisterRequest request) {
        if (request == null || (!hasText(request.email()) && !hasText(request.phone()))) {
            throw registerRefusal("email,phone", "IDENTIFIER_REQUIRED", "Email ou téléphone requis");
        }
        if (!hasText(request.password()) || request.password().length() < 12) {
            throw registerRefusal("password", "WEAK_PASSWORD",
                    "Le mot de passe doit contenir au moins 12 caractères");
        }
        if (!hasText(request.countryCode())) {
            throw registerRefusal("countryCode", "COUNTRY_REQUIRED", "Code pays requis");
        }
        if (hasText(request.phone()) && !request.phone().matches("\\+[1-9]\\d{1,14}")) {
            throw registerRefusal("phone", "PHONE_INVALID", "Le numéro doit être au format E.164");
        }
        try {
            DisplayNameRule.require(request.displayName());
        } catch (ApiException refused) {
            log.info("event=REGISTER_VALIDATION_REFUSED field=displayName code={}", refused.getCode());
            throw refused;
        }
        if (hasText(request.timezone())) {
            try {
                ZoneId.of(request.timezone());
            } catch (RuntimeException exception) {
                throw registerRefusal("timezone", "TIMEZONE_INVALID", "Fuseau horaire IANA invalide");
            }
        }
    }

    /** Le refus, journalise par NOM DE CHAMP et par CODE, jamais par valeur. */
    private ApiException registerRefusal(String field, String code, String message) {
        log.info("event=REGISTER_VALIDATION_REFUSED field={} code={}", field, code);
        return new ApiException(code, message, HttpStatus.BAD_REQUEST);
    }

    private boolean hasText(String value) {
        return value != null && !value.isBlank();
    }

    private String clean(String value) {
        return hasText(value) ? value.trim().toLowerCase() : null;
    }

    /**
     * La forme internationale d'un identifiant fait UNIQUEMENT de chiffres.
     *
     * <p><strong>Ce que cela repare.</strong> L'inscription n'enregistre que du
     * E.164 -- {@code validateRegisterRequest} refuse tout le reste avant meme le
     * controle d'unicite. La connexion, elle, cherchait l'identifiant tel quel :
     * « 237655123456 » ne trouvait pas le compte enregistre sous
     * « +237655123456 », et la personne lisait « Identifiant ou mot de passe
     * invalide » alors que son mot de passe etait bon.</p>
     *
     * <p><strong>Pourquoi seulement le signe plus, et aucun indicatif.</strong>
     * Ajouter un indicatif supposerait de connaitre le pays -- or on ne connait
     * pas encore la personne, c'est justement ce qu'on cherche. Et auth-service
     * n'a aucun acces a l'indicatif : {@code CountryValidationResult} porte la
     * langue, le fuseau et la devise, pas le code telephonique. Prefixer le signe
     * plus, en revanche, ne suppose rien : la valeur obtenue ne peut correspondre
     * qu'au compte dont le E.164 est exactement celui-la. Aucune ambiguite, et
     * aucune recherche supplementaire quand la premiere a deja trouve.</p>
     *
     * <p><strong>La forme NATIONALE (« 655123456 ») reste du ressort du client</strong>,
     * qui connait l'indicatif : {@code normalizeLoginIdentifier} de
     * {@code src/features/auth/phone.ts} la met au format avant l'envoi. Un client
     * qui ne le ferait pas ne sera pas reconnu -- c'est une limite assumee, et la
     * fermer demanderait soit l'indicatif dans le resultat de validation du pays,
     * soit une colonne normalisee, donc une migration.</p>
     *
     * @return la forme prefixee, ou une chaine vide si l'identifiant n'est pas
     *     fait de chiffres -- une chaine vide ne correspond a aucun compte.
     */
    /**
     * La forme NATIONALE d'un identifiant international, pour les comptes
     * anterieurs a la regle E.164 (G2, point 3).
     *
     * <p>« +237655123456 » devient « 655123456 » lorsque l'indicatif declare est
     * « +237 ». Aucune reecriture en base : c'est une recherche de PLUS, la
     * derniere, et elle ne part que si la propriete est posee.</p>
     *
     * <p>Le prefixe « 0 » n'est pas remis : un numero local etait enregistre tel
     * qu'il avait ete saisi, et le mobile ne l'a jamais envoye avec un zero de
     * tete -- {@code toE164} le retire depuis toujours.</p>
     *
     * @return la forme nationale, ou une chaine vide si elle ne s'applique pas --
     *     une chaine vide ne correspond a aucun compte.
     */
    private String legacyNationalForm(String identifier) {
        if (legacyPhoneCallingCode == null || legacyPhoneCallingCode.isBlank()) {
            return "";
        }
        String prefix = legacyPhoneCallingCode.trim();
        if (identifier == null || !identifier.startsWith(prefix) || identifier.length() <= prefix.length()) {
            return "";
        }
        String national = identifier.substring(prefix.length());
        // Six chiffres au moins : en deca, ce n'est pas un numero national.
        return national.matches("[0-9]{6,15}") ? national : "";
    }

    private String internationalForm(String identifier) {
        if (identifier == null || identifier.isBlank() || !identifier.matches("[0-9]{6,15}")) {
            return "";
        }
        return "+" + identifier;
    }
}
