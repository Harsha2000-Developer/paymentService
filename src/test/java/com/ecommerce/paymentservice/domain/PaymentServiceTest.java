package com.ecommerce.paymentservice.domain;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.ecommerce.paymentservice.config.AppProperties;
import com.ecommerce.paymentservice.domain.Payment.Status;
import com.ecommerce.paymentservice.events.OutboxWriter;
import com.ecommerce.paymentservice.events.PaymentEvents;
import com.ecommerce.paymentservice.events.Topics;
import com.ecommerce.paymentservice.gateway.SimulatedPaymentGateway;
import com.ecommerce.paymentservice.persistence.PaymentRepository;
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
    private PaymentRepository payments;
    @Mock
    private OutboxWriter outbox;

    private PaymentGateway gateway;
    private final SimpleMeterRegistry meters = new SimpleMeterRegistry();
    private PaymentService service;

    @BeforeEach
    void setUp() {
        gateway = Mockito.spy(new SimulatedPaymentGateway(new AppProperties(null, null, null,
                new AppProperties.Payments(new BigDecimal("100.00")))));
        service = new PaymentService(payments, gateway, outbox, meters);
        when(payments.lock(ORDER)).thenReturn(Optional.empty());
        when(payments.save(any())).thenAnswer(call -> call.getArgument(0));
    }

    @Test
    void authorizesWithinLimit() {
        Payment payment = service.authorize(ORDER, CUSTOMER, AMOUNT);

        assertThat(payment.getStatus()).isEqualTo(Status.AUTHORIZED);
        verify(outbox).append(Topics.PAYMENTS, ORDER.toString(), PaymentEvents.AUTHORIZED,
                new PaymentEvents.PaymentAuthorized(ORDER, "sim_" + ORDER, AMOUNT));
        assertThat(meters.counter("payments.authorizations", "outcome", "authorized").count()).isEqualTo(1);
    }

    @Test
    void declinesAboveLimit() {
        Payment payment = service.authorize(ORDER, CUSTOMER, new BigDecimal("100.01"));

        assertThat(payment.getStatus()).isEqualTo(Status.DECLINED);
        verify(outbox).append(Topics.PAYMENTS, ORDER.toString(), PaymentEvents.DECLINED,
                new PaymentEvents.PaymentDeclined(ORDER, SimulatedPaymentGateway.LIMIT_EXCEEDED));
    }

    @Test
    void repeatedAuthorizeAnswersAgainWithoutCallingGateway() {
        when(payments.lock(ORDER)).thenReturn(Optional.of(Payment.authorized(ORDER, CUSTOMER, AMOUNT, "ref")));

        service.authorize(ORDER, CUSTOMER, new BigDecimal("49.980"));

        verify(gateway, never()).authorize(any(), any(), any());
        verify(outbox).append(Topics.PAYMENTS, ORDER.toString(), PaymentEvents.AUTHORIZED,
                new PaymentEvents.PaymentAuthorized(ORDER, "ref", AMOUNT));
    }

    @Test
    void differentAmountForSameOrderIsAConflict() {
        when(payments.lock(ORDER)).thenReturn(Optional.of(Payment.authorized(ORDER, CUSTOMER, AMOUNT, "ref")));

        assertThatThrownBy(() -> service.authorize(ORDER, CUSTOMER, BigDecimal.TEN))
                .isInstanceOf(ConflictException.class)
                .extracting("code").isEqualTo("PAYMENT_TERMS_CHANGED");
        verify(outbox, never()).append(anyString(), anyString(), anyString(), any());
    }

    @Test
    void authorizeAfterVoidIsDeclined() {
        when(payments.lock(ORDER)).thenReturn(Optional.of(Payment.voidedBeforeAuthorization(ORDER)));

        service.authorize(ORDER, CUSTOMER, AMOUNT);

        verify(gateway, never()).authorize(any(), any(), any());
        verify(outbox).append(Topics.PAYMENTS, ORDER.toString(), PaymentEvents.DECLINED,
                new PaymentEvents.PaymentDeclined(ORDER, PaymentService.PAYMENT_VOIDED));
    }

    @Test
    void voidLiftsAuthorizationOnce() {
        Payment authorized = Payment.authorized(ORDER, CUSTOMER, AMOUNT, "ref");
        when(payments.lock(ORDER)).thenReturn(Optional.of(authorized));

        service.voidPayment(ORDER);
        service.voidPayment(ORDER);

        assertThat(authorized.getStatus()).isEqualTo(Status.VOIDED);
        verify(gateway).voidAuthorization("ref");
        verify(outbox, Mockito.times(2)).append(Topics.PAYMENTS, ORDER.toString(), PaymentEvents.VOIDED,
                new PaymentEvents.PaymentVoided(ORDER));
    }

    @Test
    void voidBeforeAuthorizeLeavesATombstone() {
        Payment payment = service.voidPayment(ORDER);

        assertThat(payment.getStatus()).isEqualTo(Status.VOIDED);
        assertThat(payment.getAmount()).isNull();
        verify(payments).save(payment);
    }

    @Test
    void voidOfDeclinedNeedsNoGateway() {
        Payment declined = Payment.declined(ORDER, CUSTOMER, AMOUNT, "CARD_DECLINED");
        when(payments.lock(ORDER)).thenReturn(Optional.of(declined));

        service.voidPayment(ORDER);

        assertThat(declined.getStatus()).isEqualTo(Status.VOIDED);
        verify(gateway, never()).voidAuthorization(anyString());
    }

    @Test
    void getReportsMissingPayment() {
        when(payments.findById(ORDER)).thenReturn(Optional.empty());
        assertThatThrownBy(() -> service.get(ORDER)).isInstanceOf(NotFoundException.class)
                .extracting("code").isEqualTo("PAYMENT_NOT_FOUND");
    }
}
