package com.yeyamo_mobile.api.ticket_service.application;

import static org.assertj.core.api.Assertions.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.*;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import com.yeyamo_mobile.api.ticket_service.domain.model.TicketCategory;
import com.yeyamo_mobile.api.ticket_service.domain.model.TicketStatus;
import com.yeyamo_mobile.api.ticket_service.infrastructure.outbox.OutboxService;
import com.yeyamo_mobile.api.ticket_service.infrastructure.persistence.*;

/**
 * T2-C 8 — Le rappel J-2, et ses garde-fous.
 *
 * <p>Rien n'existait : un billet obtenu des semaines a l'avance restait dans
 * « Mes billets » sans que rien ne vienne rappeler la date.</p>
 *
 * <p><strong>Ce qui garantit l'absence de doublon.</strong> Le marquage
 * {@code reminder_sent_at} est pose par un {@code UPDATE ... WHERE
 * reminder_sent_at IS NULL}, qui ne modifie une ligne QUE pour la premiere
 * instance qui l'execute. L'envoi n'a lieu que si cet {@code UPDATE} a touche une
 * ligne -- c'est le verrou, sans table de verrous ni coordination externe.</p>
 */
class TicketReminderJMinusTwoTest {

    private final SpringTicketRepository tickets = mock(SpringTicketRepository.class);
    private final SpringTicketTypeRepository types = mock(SpringTicketTypeRepository.class);
    private final EventDetailsClient events = mock(EventDetailsClient.class);
    private final OutboxService outbox = mock(OutboxService.class);

    private TicketReminderService service;

    private static final Instant NOW = Instant.parse("2026-12-24T08:00:00Z");
    private static final String EVENT = "88266aca-b596-4c4e-ab3e-b913aeadd4c0";

    @BeforeEach
    void setUp() {
        service = new TicketReminderService(tickets, types, events, outbox);
        TicketTypeEntity type = new TicketTypeEntity();
        type.setCategory(TicketCategory.VIP);
        when(types.findById(any())).thenReturn(Optional.of(type));
        // Par defaut, le marquage reussit : c'est cette instance qui l'emporte.
        when(tickets.markReminderSent(any(), any())).thenReturn(1);
    }

    private TicketEntity ticket() {
        TicketEntity ticket = new TicketEntity();
        ticket.setId(UUID.randomUUID());
        ticket.setEventId(EVENT);
        ticket.setOwnerUserId("holder-1");
        ticket.setTicketTypeId(UUID.randomUUID());
        ticket.setStatus(TicketStatus.VALID);
        return ticket;
    }

    private void eventStartsAt(Instant startAt) {
        when(events.find(EVENT)).thenReturn(Optional.of(new EventDetailsClient.EventDetails(
                UUID.fromString(EVENT), 500, "partner-1", "owner-1", startAt,
                startAt.plus(3, ChronoUnit.HOURS), "CM", "Concert", UUID.randomUUID(),
                "Palais des sports", "PUBLISHED", null)));
    }

    /** Un billet a J-2 recoit exactement un rappel. */
    @Test
    void aTicketTwoDaysBeforeGetsOneReminder() {
        when(tickets.findPendingReminders(TicketStatus.VALID)).thenReturn(List.of(ticket()));
        eventStartsAt(NOW.plus(2, ChronoUnit.DAYS).plus(4, ChronoUnit.HOURS));

        assertThat(service.sendOnce(NOW)).isEqualTo(1);
        verify(outbox).publishTicketReminder(anyString(), eq(EVENT), eq("holder-1"), eq("VIP"),
                eq("Concert"), any(), eq("Palais des sports"));
    }

    /** Rejouer la tache n'envoie rien de plus : le marquage refuse. */
    @Test
    void replayingTheTaskSendsNothingMore() {
        when(tickets.findPendingReminders(TicketStatus.VALID)).thenReturn(List.of(ticket()));
        eventStartsAt(NOW.plus(2, ChronoUnit.DAYS).plus(4, ChronoUnit.HOURS));
        // Une autre instance a deja marque ce billet.
        when(tickets.markReminderSent(any(), any())).thenReturn(0);

        assertThat(service.sendOnce(NOW)).isZero();
        verify(outbox, never()).publishTicketReminder(anyString(), anyString(), anyString(), anyString(),
                anyString(), any(), anyString());
    }

    /** Un evenement a J-3 ou a J-1 n'est pas dans la fenetre. */
    @Test
    void threeDaysAndOneDayAreOutsideTheWindow() {
        assertThat(service.isDue(NOW.plus(3, ChronoUnit.DAYS).plus(1, ChronoUnit.HOURS), NOW)).isFalse();
        assertThat(service.isDue(NOW.plus(1, ChronoUnit.DAYS), NOW)).isFalse();
        // Les bornes exactes : [J+2, J+3[.
        assertThat(service.isDue(NOW.plus(2, ChronoUnit.DAYS), NOW)).isTrue();
        assertThat(service.isDue(NOW.plus(3, ChronoUnit.DAYS).minusMillis(1), NOW)).isTrue();
        assertThat(service.isDue(NOW.plus(3, ChronoUnit.DAYS), NOW)).isFalse();
    }

    /** Un evenement a J-3 ne declenche aucun envoi. */
    @Test
    void anEventThreeDaysAwaySendsNothing() {
        when(tickets.findPendingReminders(TicketStatus.VALID)).thenReturn(List.of(ticket()));
        eventStartsAt(NOW.plus(3, ChronoUnit.DAYS).plus(2, ChronoUnit.HOURS));

        assertThat(service.sendOnce(NOW)).isZero();
        verify(tickets, never()).markReminderSent(any(), any());
    }

    /**
     * Un billet annule ne recoit rien.
     *
     * <p>Il n'est meme pas lu : la requete ne retient que {@code VALID}. C'est ce
     * qui fait qu'une annulation entre l'obtention et J-2 eteint le rappel sans
     * aucun traitement particulier.</p>
     */
    @Test
    void aCancelledTicketIsNeverEvenRead() {
        service.sendOnce(NOW);
        verify(tickets).findPendingReminders(TicketStatus.VALID);
        verify(tickets, never()).findPendingReminders(TicketStatus.CANCELLED);
        verify(tickets, never()).findPendingReminders(TicketStatus.USED);
    }

    /** Un evenement introuvable est ecarte, sans marquer le billet. */
    @Test
    void anUnknownEventIsSkippedWithoutMarking() {
        when(tickets.findPendingReminders(TicketStatus.VALID)).thenReturn(List.of(ticket()));
        when(events.find(EVENT)).thenReturn(Optional.empty());

        assertThat(service.sendOnce(NOW)).isZero();
        verify(tickets, never()).markReminderSent(any(), any());
    }

    /** Mille billets d'un meme evenement ne font qu'une requete a event-service. */
    @Test
    void theEventIsResolvedOnlyOncePerEvent() {
        when(tickets.findPendingReminders(TicketStatus.VALID))
                .thenReturn(List.of(ticket(), ticket(), ticket()));
        eventStartsAt(NOW.plus(2, ChronoUnit.DAYS).plus(4, ChronoUnit.HOURS));

        assertThat(service.sendOnce(NOW)).isEqualTo(3);
        verify(events, times(1)).find(EVENT);
    }

    /** L'heure et le fuseau sont declares, pas deduits de la machine. */
    @Test
    void theScheduleIsDeclaredWithItsZone() {
        String source = read(Path.of(
                "src/main/java/com/yeyamo_mobile/api/ticket_service/application/TicketReminderService.java"));
        assertThat(source).contains("zone = \"Africa/Douala\"");
        assertThat(source).contains("yeyamo.tickets.scheduler.reminder-cron:0 0 9 * * *");
    }

    /** Aucune donnee personnelle dans les journaux de la tache. */
    @Test
    void nothingPersonalIsLogged() {
        String source = read(Path.of(
                "src/main/java/com/yeyamo_mobile/api/ticket_service/application/TicketReminderService.java"));
        source.lines()
                .filter(line -> line.contains("log."))
                .forEach(line -> {
                    assertThat(line).doesNotContain("ownerUserId");
                    assertThat(line).doesNotContain("email");
                    assertThat(line).doesNotContain("title");
                });
    }

    /** Le marquage est bien conditionnel : c'est lui, le verrou. */
    @Test
    void theMarkingIsTheLock() {
        String repository = read(Path.of(
                "src/main/java/com/yeyamo_mobile/api/ticket_service/infrastructure/persistence/SpringTicketRepository.java"));
        assertThat(repository).contains("where t.id = :id and t.reminderSentAt is null");

        String migration = read(Path.of("src/main/resources/db/migration/V8__ticket_reminder_marking.sql"));
        assertThat(migration).contains("ADD COLUMN IF NOT EXISTS reminder_sent_at");
        String statements = migration.lines()
                .filter(line -> !line.trim().startsWith("--"))
                .reduce("", (left, right) -> left + "\n" + right)
                .toUpperCase(java.util.Locale.ROOT);
        assertThat(statements).doesNotContain("DELETE");
        assertThat(statements).doesNotContain("TRUNCATE");
    }

    private String read(Path relative) {
        try {
            return Files.readString(relative, StandardCharsets.UTF_8);
        } catch (java.io.IOException exception) {
            throw new IllegalStateException("fichier introuvable : " + relative, exception);
        }
    }
}
