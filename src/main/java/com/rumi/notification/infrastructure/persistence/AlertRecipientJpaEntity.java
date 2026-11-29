package com.rumi.notification.infrastructure.persistence;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.IdClass;
import jakarta.persistence.Table;

import java.io.Serializable;
import java.util.Objects;
import java.util.UUID;

/**
 * One row of alert_recipients: only the user, the building, the email and the alert phone (Ley 29733, minimization).
 */
@Entity
@Table(name = "alert_recipients")
@IdClass(AlertRecipientJpaEntity.Key.class)
public class AlertRecipientJpaEntity {

    @Id
    @Column(name = "user_id")
    private UUID userId;

    @Id
    @Column(name = "building_id")
    private UUID buildingId;

    @Column(name = "email", nullable = false, length = 254)
    private String email;

    @Column(name = "phone", length = 12)
    private String phone;

    protected AlertRecipientJpaEntity() {
    }

    public AlertRecipientJpaEntity(UUID userId, UUID buildingId, String email, String phone) {
        this.userId = userId;
        this.buildingId = buildingId;
        this.email = email;
        this.phone = phone;
    }

    public UUID getUserId() {
        return userId;
    }

    public UUID getBuildingId() {
        return buildingId;
    }

    public String getEmail() {
        return email;
    }

    public String getPhone() {
        return phone;
    }

    /** Primary key (user_id, building_id). */
    public static class Key implements Serializable {

        private UUID userId;
        private UUID buildingId;

        protected Key() {
        }

        public Key(UUID userId, UUID buildingId) {
            this.userId = userId;
            this.buildingId = buildingId;
        }

        @Override
        public boolean equals(Object other) {
            return other instanceof Key key && Objects.equals(userId, key.userId)
                    && Objects.equals(buildingId, key.buildingId);
        }

        @Override
        public int hashCode() {
            return Objects.hash(userId, buildingId);
        }
    }
}
