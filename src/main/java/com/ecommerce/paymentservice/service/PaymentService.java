package com.ecommerce.paymentservice.service;

import com.ecommerce.paymentservice.event.KafkaTopics;
import com.ecommerce.paymentservice.event.outgoing.EventPublisher;
import com.ecommerce.paymentservice.event.outgoing.PaymentEvents;
import com.ecommerce.paymentservice.exception.ConflictException;
import com.ecommerce.paymentservice.exception.NotFoundException;
import com.ecommerce.paymentservice.model.Payment;
import com.ecommerce.paymentservice.repository.PaymentRepository;
import com.ecommerce.paymentservice.service.PaymentGateway.GatewayResult;
import io.micrometer.core.instrument.MeterRegistry;
import java.math.BigDecimal;
import java.util.UUID;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * The payment side of the checkout saga: authorize and void payments for an order.
 *
 * <p>Every command is answered on {@code payments.v1} through the outbox, in the same transaction
 * as the payment record. Commands are idempotent per order.
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class PaymentService {

    /** Decline reason when the order's payment was voided before the authorization arrived. */
    public static final String PAYMENT_VOIDED = "PAYMENT_VOIDED";

    private final PaymentRepository paymentRepository;
    private final PaymentGateway gateway;
    private final EventPublisher eventPublisher;
    private final MeterRegistry meters;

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
    public Payment authorizePayment(UUID orderId, UUID customerId, BigDecimal amount) {
        var existing = paymentRepository.lock(orderId);
        if (existing.isPresent()) {
            Payment payment = existing.get();
            if (payment.getAmount() != null && payment.getAmount().compareTo(amount) != 0) {
                log.warn("Order {} asked to be charged {} but was already charged {}", orderId, amount,
                        payment.getAmount());
                throw new ConflictException("PAYMENT_TERMS_CHANGED",
                        "Order " + orderId + " was already paid for with a different amount");
            }
            log.info("Order {} was already handled (payment {}), sending the same answer again", orderId,
                    payment.getStatus());
            sendPaymentResult(payment);
            return payment;
        }
        log.info("Asking the payment provider to approve {} for order {}", amount, orderId);
        GatewayResult result = gateway.authorize(orderId, customerId, amount);
        Payment payment = paymentRepository.save(result.approved()
                ? Payment.authorized(orderId, customerId, amount, result.reference())
                : Payment.declined(orderId, customerId, amount, result.declineReason()));
        meters.counter("payments.authorizations", "outcome", payment.getStatus().name().toLowerCase()).increment();
        if (result.approved()) {
            log.info("Payment for order {} approved (reference {})", orderId, result.reference());
        } else {
            log.info("Payment for order {} declined: {}", orderId, result.declineReason());
        }
        sendPaymentResult(payment);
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
        Payment payment = paymentRepository.lock(orderId).orElse(null);
        if (payment == null) {
            log.info("Cancelling payment for order {} before it was ever charged", orderId);
            payment = paymentRepository.save(Payment.voidedBeforeAuthorization(orderId));
        } else if (payment.getStatus() == Payment.Status.AUTHORIZED) {
            gateway.voidAuthorization(payment.getGatewayReference());
            payment.markVoided();
            meters.counter("payments.voids").increment();
            log.info("Cancelled the approved payment for order {}", orderId);
        } else {
            payment.markVoided();
        }
        eventPublisher.publish(KafkaTopics.PAYMENTS, orderId.toString(), PaymentEvents.VOIDED,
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
    public Payment getPayment(UUID orderId) {
        return paymentRepository.findById(orderId)
                .orElseThrow(() -> {
                    log.debug("No payment found for order {}", orderId);
                    return new NotFoundException("PAYMENT_NOT_FOUND", "Payment not found");
                });
    }

    /** Tells the order service how the payment ended, as an event. */
    private void sendPaymentResult(Payment payment) {
        UUID orderId = payment.getOrderId();
        switch (payment.getStatus()) {
            case AUTHORIZED -> eventPublisher.publish(KafkaTopics.PAYMENTS, orderId.toString(), PaymentEvents.AUTHORIZED,
                    new PaymentEvents.PaymentAuthorized(orderId, payment.getGatewayReference(), payment.getAmount()));
            case DECLINED -> eventPublisher.publish(KafkaTopics.PAYMENTS, orderId.toString(), PaymentEvents.DECLINED,
                    new PaymentEvents.PaymentDeclined(orderId, payment.getDeclineReason()));
            case VOIDED -> eventPublisher.publish(KafkaTopics.PAYMENTS, orderId.toString(), PaymentEvents.DECLINED,
                    new PaymentEvents.PaymentDeclined(orderId, PAYMENT_VOIDED));
        }
    }
}
