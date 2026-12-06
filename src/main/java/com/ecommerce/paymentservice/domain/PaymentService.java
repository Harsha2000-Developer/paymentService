package com.ecommerce.paymentservice.domain;

import com.ecommerce.paymentservice.domain.PaymentGateway.GatewayResult;
import com.ecommerce.paymentservice.events.OutboxWriter;
import com.ecommerce.paymentservice.events.PaymentEvents;
import com.ecommerce.paymentservice.events.Topics;
import com.ecommerce.paymentservice.persistence.PaymentRepository;
import io.micrometer.core.instrument.MeterRegistry;
import java.math.BigDecimal;
import java.util.UUID;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * The payment side of the checkout saga: authorize and void payments for an order.
 *
 * <p>Every command is answered on {@code payments.v1} through the outbox, in the same transaction
 * as the payment record. Commands are idempotent per order.
 */
@Service
public class PaymentService {

    /** Decline reason when the order's payment was voided before the authorization arrived. */
    public static final String PAYMENT_VOIDED = "PAYMENT_VOIDED";

    private final PaymentRepository payments;
    private final PaymentGateway gateway;
    private final OutboxWriter outbox;
    private final MeterRegistry meters;

    /**
     * Creates the service.
     *
     * @param payments payment storage
     * @param gateway the payment provider
     * @param outbox writes replies in the caller's transaction
     * @param meters records outcomes
     */
    public PaymentService(PaymentRepository payments, PaymentGateway gateway, OutboxWriter outbox,
            MeterRegistry meters) {
        this.payments = payments;
        this.gateway = gateway;
        this.outbox = outbox;
        this.meters = meters;
    }

    /**
     * Authorizes the order's amount once.
     *
     * @param orderId the order
     * @param customerId who pays
     * @param amount amount in USD
     * @return the payment
     * @throws ConflictException if the order was already authorized for a different amount
     */
    @Transactional
    public Payment authorize(UUID orderId, UUID customerId, BigDecimal amount) {
        var existing = payments.lock(orderId);
        if (existing.isPresent()) {
            Payment payment = existing.get();
            if (payment.getAmount() != null && payment.getAmount().compareTo(amount) != 0) {
                throw new ConflictException("PAYMENT_TERMS_CHANGED",
                        "Order " + orderId + " was already paid for with a different amount");
            }
            reply(payment);
            return payment;
        }
        GatewayResult result = gateway.authorize(orderId, customerId, amount);
        Payment payment = payments.save(result.approved()
                ? Payment.authorized(orderId, customerId, amount, result.reference())
                : Payment.declined(orderId, customerId, amount, result.declineReason()));
        meters.counter("payments.authorizations", "outcome", payment.getStatus().name().toLowerCase()).increment();
        reply(payment);
        return payment;
    }

    /**
     * Cancels the order's payment. Voiding before the authorization arrives records the void, so
     * the late authorization is declined.
     *
     * @param orderId the order
     * @return the payment
     */
    @Transactional
    public Payment voidPayment(UUID orderId) {
        Payment payment = payments.lock(orderId).orElse(null);
        if (payment == null) {
            payment = payments.save(Payment.voidedBeforeAuthorization(orderId));
        } else if (payment.getStatus() == Payment.Status.AUTHORIZED) {
            gateway.voidAuthorization(payment.getGatewayReference());
            payment.markVoided();
            meters.counter("payments.voids").increment();
        } else {
            payment.markVoided();
        }
        outbox.append(Topics.PAYMENTS, orderId.toString(), PaymentEvents.VOIDED,
                new PaymentEvents.PaymentVoided(orderId));
        return payment;
    }

    /**
     * Finds an order's payment.
     *
     * @param orderId the order
     * @return the payment
     * @throws NotFoundException if there is none
     */
    @Transactional(readOnly = true)
    public Payment get(UUID orderId) {
        return payments.findById(orderId)
                .orElseThrow(() -> new NotFoundException("PAYMENT_NOT_FOUND", "Payment not found"));
    }

    private void reply(Payment payment) {
        UUID orderId = payment.getOrderId();
        switch (payment.getStatus()) {
            case AUTHORIZED -> outbox.append(Topics.PAYMENTS, orderId.toString(), PaymentEvents.AUTHORIZED,
                    new PaymentEvents.PaymentAuthorized(orderId, payment.getGatewayReference(), payment.getAmount()));
            case DECLINED -> outbox.append(Topics.PAYMENTS, orderId.toString(), PaymentEvents.DECLINED,
                    new PaymentEvents.PaymentDeclined(orderId, payment.getDeclineReason()));
            case VOIDED -> outbox.append(Topics.PAYMENTS, orderId.toString(), PaymentEvents.DECLINED,
                    new PaymentEvents.PaymentDeclined(orderId, PAYMENT_VOIDED));
        }
    }
}
