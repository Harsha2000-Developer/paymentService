package com.ecommerce.paymentservice.gateway;

import com.ecommerce.paymentservice.config.AppProperties;
import com.ecommerce.paymentservice.service.PaymentGateway;
import java.math.BigDecimal;
import java.util.UUID;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;

/**
 * Stand-in for a real payment provider. It approves amounts up to {@code app.payments.approval-limit}
 * and declines larger ones with {@code LIMIT_EXCEEDED}, which makes the decline path of checkout easy
 * to exercise. Replace this bean with a provider client (Stripe, Adyen) for real payments.
 */
@Component
@Slf4j
public class SimulatedPaymentGateway implements PaymentGateway {

    /** Decline reason for amounts above the limit. */
    public static final String LIMIT_EXCEEDED = "LIMIT_EXCEEDED";

    private final BigDecimal approvalLimit;

    /**
     * Creates the gateway.
     *
     * @param properties supplies the approval limit
     */
    public SimulatedPaymentGateway(AppProperties properties) {
        this.approvalLimit = properties.payments().approvalLimit();
    }

    @Override
    public GatewayResult authorize(UUID orderId, UUID customerId, BigDecimal amount) {
        if (amount.compareTo(approvalLimit) > 0) {
            return GatewayResult.declined(LIMIT_EXCEEDED);
        }
        // Deterministic reference: the same order always gets the same one, like an idempotency key.
        return GatewayResult.approved("sim_" + orderId);
    }

    @Override
    public void voidAuthorization(String reference) {
        log.info("Voided simulated authorization {}", reference);
    }
}
