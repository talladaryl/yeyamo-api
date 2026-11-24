package com.yeyamo_mobile.api.ticket_service.catchup;

import java.time.Instant;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;

/** Marque qu'un rattrapage a deja ete fait, pour qu'un redemarrage ne le refasse pas. */
@Entity
@Table(name = "ticket_catchups")
public class TicketCatchup {
    @Id private String id;
    @Column(name = "rows_changed", nullable = false) private int rowsChanged;
    @Column(name = "rows_examined", nullable = false) private int rowsExamined;
    @Column(name = "completed_at", nullable = false) private Instant completedAt;

    protected TicketCatchup() {}

    public TicketCatchup(String id, int rowsChanged, int rowsExamined) {
        this.id = id;
        this.rowsChanged = rowsChanged;
        this.rowsExamined = rowsExamined;
        this.completedAt = Instant.now();
    }

    public String getId() { return id; }
    public int getRowsChanged() { return rowsChanged; }
    public int getRowsExamined() { return rowsExamined; }
    public Instant getCompletedAt() { return completedAt; }
}
