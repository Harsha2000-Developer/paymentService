package com.ecommerce.paymentservice.event.incoming;

import jakarta.validation.constraints.DecimalMin;
import jakarta.validation.constraints.Digits;
import jakarta.validation.constraints.NotNull;
import java.math.BigDecimal;
import java.util.UUID;

/** Commands this service consumes, with the rules they must meet. */
public final class IncomingEventPayloads {

    /** Command: authorize an order's amount. */
    public static final String AUTHORIZE_PAYMENT = "com.ecommerce.payments.AuthorizePayment";
    /** Command: cancel an order's payment. */
    public static final String VOID_PAYMENT = "com.ecommerce.payments.VoidPayment";

    private IncomingEventPayloads() {}

    /**
     * Authorize command.
     *
     * @param orderId the order
     * @param customerId who pays
     * @param amount amount in USD, 0.01 or more with two decimals
     */
    public record AuthorizePayment(@NotNull UUID orderId, @NotNull UUID customerId,
            @NotNull @DecimalMin("0.01") @Digits(integer = 10, fraction = 2) BigDecimal amount) {}

    /**
     * Void command.
     *
     * @param orderId the order
     */
    public record VoidPayment(@NotNull UUID orderId) {}
}
