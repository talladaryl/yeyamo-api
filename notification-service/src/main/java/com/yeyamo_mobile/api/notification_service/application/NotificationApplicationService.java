package com.yeyamo_mobile.api.notification_service.application;
import java.time.Instant;import java.util.*;import org.springframework.stereotype.Service;import org.springframework.transaction.annotation.Transactional;import com.yeyamo_mobile.api.notification_service.application.port.*;import com.yeyamo_mobile.api.notification_service.domain.*;
@Service public class NotificationApplicationService{private final NotificationRepositoryPort notifications;private final PreferenceRepositoryPort preferences;private final TemplatePort templates;private final DeliveryRepositoryPort deliveries;private final DevicePushTokenRepositoryPort devices;public NotificationApplicationService(NotificationRepositoryPort n,PreferenceRepositoryPort p,TemplatePort t,DeliveryRepositoryPort d,DevicePushTokenRepositoryPort devices){notifications=n;preferences=p;templates=t;deliveries=d;this.devices=devices;}
    java.util.function.Function<String,String> languages = id -> null;

    @org.springframework.beans.factory.annotation.Autowired
    void configureLanguageLookup(
            @org.springframework.beans.factory.annotation.Value("${yeyamo.services.user.url:http://user-service:8086}") String url,
            @org.springframework.beans.factory.annotation.Value("${yeyamo.security.internal-token:${INTERNAL_SERVICE_TOKEN:}}") String token) {
        languages = new com.yeyamo.security.hardening.mail.RecipientLanguageClient(url, token);
    }

    @Transactional
    public Optional<Notification> create(NotificationIntent intent) {
        String recipient = intent.recipientId();
        if (notifications.exists(intent.sourceEventId(), recipient)) return Optional.empty();
        NotificationPreference pref = preferences.find(recipient)
                .orElseGet(() -> preferences.save(NotificationPreference.defaults(recipient, intent.email())));
        String profile = languages.apply(recipient);
        String language = "en".equals(profile) || (profile == null && pref.locale().startsWith("en")) ? "en" : "fr";
        Map<String,String> vars = new LinkedHashMap<>(intent.variables() == null ? Map.of() : intent.variables());
        if (EmailPolicy.WEEKLY_DIGEST.equals(intent.eventType()) && "en".equals(language)
                && vars.containsKey("summaryEn")) vars.put("summary", vars.get("summaryEn"));
        if ("en".equals(language) && "Quelqu'un".equals(vars.get("actorName"))) {
            vars.put("actorName", "Someone");
        }
        boolean missing = vars.get("message") == null || vars.get("message").isBlank();
        if (missing) vars.put("message", UnknownNotificationText.of(language));
        var inApp = templates.render(intent.eventType(), NotificationChannel.IN_APP, language, vars);
        if (missing) vars.put("message", inApp.body());

        // Keep the channel policy and user opt-outs independent of the choice of language.
        RenderedTemplate email = pref.emailEnabled() && EmailPolicy.allowsEmail(intent.eventType())
                ? templates.render(intent.eventType(), NotificationChannel.EMAIL, language, vars) : null;
        RenderedTemplate push = pref.pushEnabled()
                ? templates.render(intent.eventType(), NotificationChannel.PUSH, language, vars) : null;
        var text = email == null && push == null ? null : new Notification.DeliveryText(language, email, push);
        Notification saved = notifications.save(new Notification(UUID.randomUUID(), intent.sourceEventId(),
                intent.eventType(), recipient, inApp.subject(), inApp.body(),
                intent.dataJson() == null ? "{}" : intent.dataJson(), Instant.now(), null, text));
        if (pref.inAppEnabled()) createDelivery(saved, NotificationChannel.IN_APP, recipient);
        if (email != null) createDelivery(saved, NotificationChannel.EMAIL, pref.emailAddress());
        if (push != null) {
            for (DevicePushToken device : devices.findEnabledByUserId(recipient)) {
                createDelivery(saved, NotificationChannel.PUSH, device.token());
            }
        }
        return Optional.of(saved);
    }

    private void createDelivery(Notification n,NotificationChannel channel,String destination){DeliveryStatus status=channel==NotificationChannel.IN_APP?DeliveryStatus.SENT:DeliveryStatus.PENDING;Instant delivered=channel==NotificationChannel.IN_APP?Instant.now():null;deliveries.save(new Delivery(UUID.randomUUID(),n.id(),channel,destination,status,0,channel==NotificationChannel.IN_APP?null:Instant.now(),delivered,null));}@Transactional(readOnly=true)public NotificationSlice mine(String user,int page,int size){return notifications.findByRecipient(user,Math.max(0,page),Math.max(1,Math.min(50,size)));}@Transactional(readOnly=true)public NotificationSlice unread(String user,int page,int size){return notifications.findUnreadByRecipient(user,Math.max(0,page),Math.max(1,Math.min(50,size)));}@Transactional(readOnly=true)public long unreadCount(String user){return notifications.countUnread(user);}@Transactional public Notification read(String user,UUID id){Notification n=notifications.findById(id).orElseThrow(()->new NoSuchElementException("Notification not found"));if(!n.recipientId().equals(user))throw new NoSuchElementException("Notification not found");return notifications.save(n.read(Instant.now()));}@Transactional public int readAll(String user){return notifications.markAllRead(user);}@Transactional public void delete(String user,UUID id){Notification n=notifications.findById(id).orElseThrow(()->new NoSuchElementException("Notification not found"));if(!n.recipientId().equals(user))throw new NoSuchElementException("Notification not found");notifications.delete(id);}@Transactional(readOnly=true)public NotificationPreference preferences(String user){return preferences.find(user).orElse(NotificationPreference.defaults(user,null));}@Transactional public NotificationPreference updatePreferences(String user,boolean inApp,boolean email,boolean push,String address,String token,String locale,boolean weeklyDigest){return preferences.save(new NotificationPreference(user,inApp,email,push,address,token,locale,weeklyDigest,Instant.now()));}}
