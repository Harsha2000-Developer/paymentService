package com.ecommerce.paymentservice.domain;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import jakarta.persistence.Version;
import java.math.BigDecimal;
import java.time.Instant;
import java.util.UUID;
import org.hibernate.annotations.CreationTimestamp;
import org.hibernate.annotations.UpdateTimestamp;

/**
 * The payment of one order. Its ID is the order ID, so an order is never charged twice.
 *
 * <pre>
 *   AUTHORIZED ──void──▶ VOIDED ◀──void── DECLINED
 * </pre>
 */
@Entity
@Table(name = "payments")
public class Payment {

    /** Lifecycle of a payment. */
    public enum Status {
        /** Funds are held for the order. */
        AUTHORIZED,
        /** The gateway refused; nothing is held. */
        DECLINED,
        /** Cancelled; any hold was lifted. */
        VOIDED
    }

    @Id
    @Column(name = "order_id")
    private UUID orderId;

    @Column(name = "customer_id")
    private UUID customerId;

    @Column(precision = 12, scale = 2)
    private BigDecimal amount;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 20)
    private Status status;

    @Column(name = "gateway_reference", length = 100)
    private String gatewayReference;

    @Column(name = "decline_reason", length = 40)
    private String declineReason;

    @Version
    private Long version;

    @CreationTimestamp
    @Column(name = "created_at", nullable = false, updatable = false)
    private Instant createdAt;

    @UpdateTimestamp
    @Column(name = "updated_at", nullable = false)
    private Instant updatedAt;

    /** Required by JPA. */
    protected Payment() {}

    private Payment(UUID orderId, UUID customerId, BigDecimal amount, Status status) {
        this.orderId = orderId;
        this.customerId = customerId;
        this.amount = amount;
        this.status = status;
    }

    /**
     * An authorized payment.
     *
     * @param orderId the order
     * @param customerId who pays
     * @param amount amount in USD
     * @param reference the gateway's reference
     * @return the payment
     */
    public static Payment authorized(UUID orderId, UUID customerId, BigDecimal amount, String reference) {
        Payment payment = new Payment(orderId, customerId, amount, Status.AUTHORIZED);
        payment.gatewayReference = reference;
        return payment;
    }

    /**
     * A declined payment.
     *
     * @param orderId the order
     * @param customerId who pays
     * @param amount amount in USD
     * @param reason why the gateway refused
     * @return the payment
     */
    public static Payment declined(UUID orderId, UUID customerId, BigDecimal amount, String reason) {
        Payment payment = new Payment(orderId, customerId, amount, Status.DECLINED);
        payment.declineReason = reason;
        return payment;
    }

    /**
     * A void that arrived before the authorization; a late authorization is then declined.
     *
     * @param orderId the order
     * @return the payment
     */
    public static Payment voidedBeforeAuthorization(UUID orderId) {
        return new Payment(orderId, null, null, Status.VOIDED);
    }

    /** Marks the payment cancelled. */
    public void markVoided() {
        this.status = Status.VOIDED;
    }

    /** @return the order ID */
    public UUID getOrderId() {
        return orderId;
    }

    /** @return who pays, or {@code null} for a void-only record */
    public UUID getCustomerId() {
        return customerId;
    }

    /** @return the amount in USD, or {@code null} for a void-only record */
    public BigDecimal getAmount() {
        return amount;
    }

    /** @return the status */
    public Status getStatus() {
        return status;
    }

    /** @return the gateway's reference, if authorized */
    public String getGatewayReference() {
        return gatewayReference;
    }

    /** @return why it was declined, if it was */
    public String getDeclineReason() {
        return declineReason;
    }

    /** @return when it was created */
    public Instant getCreatedAt() {
        return createdAt;
    }

    /** @return when it last changed */
    public Instant getUpdatedAt() {
        return updatedAt;
    }
}
