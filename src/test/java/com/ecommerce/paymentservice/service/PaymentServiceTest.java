package com.ecommerce.paymentservice.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.ecommerce.paymentservice.config.AppProperties;
import com.ecommerce.paymentservice.event.KafkaTopics;
import com.ecommerce.paymentservice.event.outgoing.EventPublisher;
import com.ecommerce.paymentservice.event.outgoing.PaymentEvents;
import com.ecommerce.paymentservice.exception.ConflictException;
import com.ecommerce.paymentservice.exception.NotFoundException;
import com.ecommerce.paymentservice.gateway.SimulatedPaymentGateway;
import com.ecommerce.paymentservice.model.Payment.Status;
import com.ecommerce.paymentservice.model.Payment;
import com.ecommerce.paymentservice.repository.PaymentRepository;
import io.micrometer.core.instrument.simple.SimpleMeterRegistry;
import java.math.BigDecimal;
import java.util.Optional;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.Mockito;
import org.mockito.junit.jupiter.MockitoExtension;
import org.mockito.junit.jupiter.MockitoSettings;
import org.mockito.quality.Strictness;

@ExtendWith(MockitoExtension.class)
@MockitoSettings(strictness = Strictness.LENIENT)
class PaymentServiceTest {

    private static final UUID ORDER = UUID.randomUUID();
    private static final UUID CUSTOMER = UUID.randomUUID();
    private static final BigDecimal AMOUNT = new BigDecimal("49.98");

    @Mock
    private PaymentRepository paymentRepository;
    @Mock
    private EventPublisher eventPublisher;

    private PaymentGateway gateway;
    private final SimpleMeterRegistry meters = new SimpleMeterRegistry();
    private PaymentService paymentService;

    @BeforeEach
    void setUp() {
        gateway = Mockito.spy(new SimulatedPaymentGateway(new AppProperties(null, null, null,
                new AppProperties.Payments(new BigDecimal("100.00")))));
        paymentService = new PaymentService(paymentRepository, gateway, eventPublisher, meters);
        when(paymentRepository.lock(ORDER)).thenReturn(Optional.empty());
        when(paymentRepository.save(any())).thenAnswer(call -> call.getArgument(0));
    }

    @Test
    void authorizesWithinLimit() {
        Payment payment = paymentService.authorizePayment(ORDER, CUSTOMER, AMOUNT);

        assertThat(payment.getStatus()).isEqualTo(Status.AUTHORIZED);
        verify(eventPublisher).publish(KafkaTopics.PAYMENTS, ORDER.toString(), PaymentEvents.AUTHORIZED,
                new PaymentEvents.PaymentAuthorized(ORDER, "sim_" + ORDER, AMOUNT));
        assertThat(meters.counter("payments.authorizations", "outcome", "authorized").count()).isEqualTo(1);
    }

    @Test
    void declinesAboveLimit() {
        Payment payment = paymentService.authorizePayment(ORDER, CUSTOMER, new BigDecimal("100.01"));

        assertThat(payment.getStatus()).isEqualTo(Status.DECLINED);
        verify(eventPublisher).publish(KafkaTopics.PAYMENTS, ORDER.toString(), PaymentEvents.DECLINED,
                new PaymentEvents.PaymentDeclined(ORDER, SimulatedPaymentGateway.LIMIT_EXCEEDED));
    }

    @Test
    void repeatedAuthorizeAnswersAgainWithoutCallingGateway() {
        when(paymentRepository.lock(ORDER)).thenReturn(Optional.of(Payment.authorized(ORDER, CUSTOMER, AMOUNT, "ref")));

        paymentService.authorizePayment(ORDER, CUSTOMER, new BigDecimal("49.980"));

        verify(gateway, never()).authorize(any(), any(), any());
        verify(eventPublisher).publish(KafkaTopics.PAYMENTS, ORDER.toString(), PaymentEvents.AUTHORIZED,
                new PaymentEvents.PaymentAuthorized(ORDER, "ref", AMOUNT));
    }

    @Test
    void differentAmountForSameOrderIsAConflict() {
        when(paymentRepository.lock(ORDER)).thenReturn(Optional.of(Payment.authorized(ORDER, CUSTOMER, AMOUNT, "ref")));

        assertThatThrownBy(() -> paymentService.authorizePayment(ORDER, CUSTOMER, BigDecimal.TEN))
                .isInstanceOf(ConflictException.class)
                .extracting("code").isEqualTo("PAYMENT_TERMS_CHANGED");
        verify(eventPublisher, never()).publish(anyString(), anyString(), anyString(), any());
    }

    @Test
    void authorizeAfterVoidIsDeclined() {
        when(paymentRepository.lock(ORDER)).thenReturn(Optional.of(Payment.voidedBeforeAuthorization(ORDER)));

        paymentService.authorizePayment(ORDER, CUSTOMER, AMOUNT);

        verify(gateway, never()).authorize(any(), any(), any());
        verify(eventPublisher).publish(KafkaTopics.PAYMENTS, ORDER.toString(), PaymentEvents.DECLINED,
                new PaymentEvents.PaymentDeclined(ORDER, PaymentService.PAYMENT_VOIDED));
    }

    @Test
    void voidLiftsAuthorizationOnce() {
        Payment authorized = Payment.authorized(ORDER, CUSTOMER, AMOUNT, "ref");
        when(paymentRepository.lock(ORDER)).thenReturn(Optional.of(authorized));

        paymentService.voidPayment(ORDER);
        paymentService.voidPayment(ORDER);

        assertThat(authorized.getStatus()).isEqualTo(Status.VOIDED);
        verify(gateway).voidAuthorization("ref");
        verify(eventPublisher, Mockito.times(2)).publish(KafkaTopics.PAYMENTS, ORDER.toString(), PaymentEvents.VOIDED,
                new PaymentEvents.PaymentVoided(ORDER));
    }

    @Test
    void voidBeforeAuthorizeLeavesATombstone() {
        Payment payment = paymentService.voidPayment(ORDER);

        assertThat(payment.getStatus()).isEqualTo(Status.VOIDED);
        assertThat(payment.getAmount()).isNull();
        verify(paymentRepository).save(payment);
    }

    @Test
    void voidOfDeclinedNeedsNoGateway() {
        Payment declined = Payment.declined(ORDER, CUSTOMER, AMOUNT, "CARD_DECLINED");
        when(paymentRepository.lock(ORDER)).thenReturn(Optional.of(declined));

        paymentService.voidPayment(ORDER);

        assertThat(declined.getStatus()).isEqualTo(Status.VOIDED);
        verify(gateway, never()).voidAuthorization(anyString());
    }

    @Test
    void getReportsMissingPayment() {
        when(paymentRepository.findById(ORDER)).thenReturn(Optional.empty());
        assertThatThrownBy(() -> paymentService.getPayment(ORDER)).isInstanceOf(NotFoundException.class)
                .extracting("code").isEqualTo("PAYMENT_NOT_FOUND");
    }
}
