package com.ecommerce.paymentservice.event.outgoing;

import java.math.BigDecimal;
import java.util.UUID;

/** Replies published on {@code payments.v1}, keyed by order ID. */
public final class PaymentEvents {

    /** The amount was authorized. */
    public static final String AUTHORIZED = "com.ecommerce.payments.PaymentAuthorized";
    /** The payment was declined; nothing was charged. */
    public static final String DECLINED = "com.ecommerce.payments.PaymentDeclined";
    /** An authorization was cancelled; the hold on the customer's funds is lifted. */
    public static final String VOIDED = "com.ecommerce.payments.PaymentVoided";

    private PaymentEvents() {}

    /**
     * Payment authorized.
     *
     * @param orderId the order
     * @param paymentId the gateway's reference
     * @param amount authorized amount in USD
     */
    public record PaymentAuthorized(UUID orderId, String paymentId, BigDecimal amount) {}

    /**
     * Payment declined.
     *
     * @param orderId the order
     * @param reason {@code LIMIT_EXCEEDED}, {@code CARD_DECLINED} or {@code PAYMENT_VOIDED}
     */
    public record PaymentDeclined(UUID orderId, String reason) {}

    /**
     * Authorization cancelled.
     *
     * @param orderId the order
     */
    public record PaymentVoided(UUID orderId) {}
}
