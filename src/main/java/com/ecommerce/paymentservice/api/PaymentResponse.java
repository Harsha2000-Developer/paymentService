package com.ecommerce.paymentservice.api;

import com.ecommerce.paymentservice.domain.Payment;
import io.swagger.v3.oas.annotations.media.Schema;
import java.math.BigDecimal;
import java.time.Instant;
import java.util.UUID;

/**
 * An order's payment, for support and operations.
 *
 * @param orderId the order
 * @param customerId who pays
 * @param amount amount in USD
 * @param status {@code AUTHORIZED}, {@code DECLINED} or {@code VOIDED}
 * @param declineReason why it was declined
 * @param createdAt creation time
 * @param updatedAt last change time
 */
@Schema(name = "Payment")
public record PaymentResponse(UUID orderId, UUID customerId, BigDecimal amount, String status, String declineReason,
        Instant createdAt, Instant updatedAt) {

    /**
     * Maps an entity to its API form. The gateway reference is not exposed.
     *
     * @param payment the payment
     * @return the response body
     */
    public static PaymentResponse from(Payment payment) {
        return new PaymentResponse(payment.getOrderId(), payment.getCustomerId(), payment.getAmount(),
                payment.getStatus().name(), payment.getDeclineReason(), payment.getCreatedAt(), payment.getUpdatedAt());
    }
}
