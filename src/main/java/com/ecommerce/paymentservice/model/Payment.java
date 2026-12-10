package com.ecommerce.paymentservice.model;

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
import lombok.AccessLevel;
import lombok.Getter;
import lombok.NoArgsConstructor;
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
@NoArgsConstructor(access = AccessLevel.PROTECTED)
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
    @Getter
    private UUID orderId;

    @Column(name = "customer_id")
    @Getter
    private UUID customerId;

    @Column(precision = 12, scale = 2)
    @Getter
    private BigDecimal amount;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 20)
    @Getter
    private Status status;

    @Column(name = "gateway_reference", length = 100)
    @Getter
    private String gatewayReference;

    @Column(name = "decline_reason", length = 40)
    @Getter
    private String declineReason;

    @Version
    private Long version;

    @CreationTimestamp
    @Column(name = "created_at", nullable = false, updatable = false)
    @Getter
    private Instant createdAt;

    @UpdateTimestamp
    @Column(name = "updated_at", nullable = false)
    @Getter
    private Instant updatedAt;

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
}
