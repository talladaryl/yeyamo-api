package com.yeyamo_mobile.api.notification_service;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.lang.reflect.Method;
import java.util.Set;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.core.env.Environment;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.scheduling.config.CronTask;
import org.springframework.scheduling.config.ScheduledTaskHolder;

import com.yeyamo_mobile.api.notification_service.application.ReengagementDigestService;

/**
 * AP 3.2 - notification-service demarre MEME SI la propriete du resume est absente.
 *
 * <p><strong>La question de Daryl.</strong> {@code yeyamo.reengagement.cron} vient
 * d'etre ajoutee a cloud-conf-yeyamo. Si elle manquait -- oubli, mauvaise branche
 * de configuration, serveur de configuration injoignable au demarrage -- le
 * service demarrerait-il ?</p>
 *
 * <p><strong>La reponse, et pourquoi elle tient.</strong> Oui.
 * {@code ReengagementDigestService:82} ecrit
 * {@code @Scheduled(cron = "${yeyamo.reengagement.cron:0 0 10 * * *}")}. Le
 * {@code :} introduit une valeur par DEFAUT : Spring resout le marqueur a
 * {@code 0 0 10 * * *} quand la propriete n'existe pas. Sans ce {@code :}, un
 * {@code ${...}} non resolu leve
 * {@code IllegalArgumentException: Could not resolve placeholder} pendant la
 * post-construction, et le contexte echoue -- donc le conteneur redemarre en
 * boucle, exactement comme notification-service l'a fait sur l'incident V13.</p>
 *
 * <p><strong>Pourquoi ce test ne se contente pas de lire l'annotation.</strong>
 * Lire la chaine prouverait que le {@code :} est ecrit, pas que Spring le resout
 * ni que la tache est bien enregistree. Ce test DEMARRE le contexte, avec la
 * planification ACTIVE -- le profil de test du module pose normalement
 * {@code spring.task.scheduling.enabled=false}, ce qui aurait rendu la
 * verification vide -- et sans la propriete. Il lit ensuite la tache reellement
 * planifiee.</p>
 */
@SpringBootTest(properties = {
        // La planification est coupee dans le profil de test du module : on la
        // rallume ici, sinon aucune tache ne serait enregistree et ce test
        // passerait sans rien prouver.
        "spring.task.scheduling.enabled=true",
        // Et surtout : la propriete n'est PAS definie. C'est tout l'objet du test.
})
class StartsWithoutTheDigestCronPropertyTest {

    @Autowired
    private Environment environment;

    @Autowired
    private ScheduledTaskHolder scheduledTasks;

    @Test
    @DisplayName("le contexte demarre sans yeyamo.reengagement.cron")
    void theContextStartsWithoutTheProperty() {
        assertNull(environment.getProperty("yeyamo.reengagement.cron"),
                "la propriete est definie quelque part : ce test ne prouve plus rien");
        // Si on arrive ici, le contexte a demarre. C'est la reponse.
        assertNotNull(scheduledTasks);
    }

    @Test
    @DisplayName("et la tache est planifiee sur la valeur par defaut de l'annotation")
    void andTheTaskIsScheduledOnTheAnnotationDefault() throws NoSuchMethodException {
        Method scan = ReengagementDigestService.class.getMethod("scan");
        String expected = scan.getAnnotation(Scheduled.class).cron();
        assertTrue(expected.contains("0 0 10 * * *"),
                "l'annotation ne porte plus l'heure attendue : " + expected);

        Set<String> expressions = scheduledTasks.getScheduledTasks().stream()
                .map(task -> task.getTask() instanceof CronTask cron ? cron.getExpression() : null)
                .filter(java.util.Objects::nonNull)
                .collect(java.util.stream.Collectors.toSet());

        assertTrue(expressions.contains("0 0 10 * * *"),
                "la tache du resume n'est pas planifiee sur la valeur par defaut. "
                        + "Expressions enregistrees : " + expressions);
    }

    @Test
    @DisplayName("aucun marqueur non resolu ne subsiste dans l'expression")
    void noUnresolvedPlaceholderRemains() {
        for (var task : scheduledTasks.getScheduledTasks()) {
            if (task.getTask() instanceof CronTask cron) {
                assertEquals(-1, cron.getExpression().indexOf("${"),
                        "un marqueur non resolu est arrive jusqu'au planificateur : "
                                + cron.getExpression());
            }
        }
    }
}
