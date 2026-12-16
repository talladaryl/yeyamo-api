package com.yeyamo_mobile.api.messaging_service.infrastructure.persistence;

import java.io.Serializable;
import java.util.Objects;
import java.util.UUID;

/** Cle composite de {@link MessageHiddenForEntity} : un message, une personne. */
public class MessageHiddenForId implements Serializable {
    private UUID messageId;
    private String userId;

    public MessageHiddenForId() {}

    public MessageHiddenForId(UUID messageId, String userId) {
        this.messageId = messageId;
        this.userId = userId;
    }

    public UUID getMessageId() { return messageId; }
    public void setMessageId(UUID messageId) { this.messageId = messageId; }
    public String getUserId() { return userId; }
    public void setUserId(String userId) { this.userId = userId; }

    @Override
    public boolean equals(Object other) {
        if (this == other) return true;
        if (other == null || getClass() != other.getClass()) return false;
        MessageHiddenForId that = (MessageHiddenForId) other;
        return Objects.equals(messageId, that.messageId) && Objects.equals(userId, that.userId);
    }

    @Override
    public int hashCode() {
        return Objects.hash(messageId, userId);
    }
}
