package com.ecommerce.paymentservice.service;

import java.math.BigDecimal;
import java.util.UUID;

/**
 * The payment provider. The order ID is passed as the provider's idempotency key, so retrying a
 * call after a timeout never charges twice.
 */
public interface PaymentGateway {

    /**
     * Asks the provider to hold an amount.
     *
     * @param orderId the order, used as idempotency key
     * @param customerId who pays
     * @param amount amount in USD
     * @return approval with a reference, or a decline with a reason
     */
    GatewayResult authorize(UUID orderId, UUID customerId, BigDecimal amount);

    /**
     * Lifts a hold.
     *
     * @param reference the reference returned by {@link #authorize}
     */
    void voidAuthorization(String reference);

    /**
     * The provider's answer.
     *
     * @param approved whether the amount is held
     * @param reference the provider's reference when approved
     * @param declineReason why not, when declined
     */
    record GatewayResult(boolean approved, String reference, String declineReason) {

        /**
         * An approval.
         *
         * @param reference the provider's reference
         * @return the result
         */
        public static GatewayResult approved(String reference) {
            return new GatewayResult(true, reference, null);
        }

        /**
         * A decline.
         *
         * @param reason why
         * @return the result
         */
        public static GatewayResult declined(String reason) {
            return new GatewayResult(false, null, reason);
        }
    }
}
