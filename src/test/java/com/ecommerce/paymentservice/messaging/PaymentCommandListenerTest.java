package com.ecommerce.paymentservice.messaging;

import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

import com.ecommerce.paymentservice.domain.ConflictException;
import com.ecommerce.paymentservice.domain.PaymentService;
import jakarta.validation.Validation;
import java.math.BigDecimal;
import java.util.UUID;
import org.apache.kafka.clients.consumer.ConsumerRecord;
import org.junit.jupiter.api.Test;
import tools.jackson.databind.json.JsonMapper;

class PaymentCommandListenerTest {

    private static final UUID ORDER = UUID.randomUUID();
    private static final UUID CUSTOMER = UUID.randomUUID();

    private final EventParser parser = new EventParser(JsonMapper.builder().findAndAddModules().build(),
            Validation.buildDefaultValidatorFactory().getValidator());
    private final Inbox inbox = mock(Inbox.class);
    private final PaymentService payments = mock(PaymentService.class);
    private final PaymentCommandListener listener = new PaymentCommandListener(parser, inbox, payments);

    @Test
    void dispatchesAuthorizeAndVoid() {
        when(inbox.firstDelivery(any())).thenReturn(true);

        listener.onMessage(record(InboundMessages.AUTHORIZE_PAYMENT,
                "{\"orderId\":\"%s\",\"customerId\":\"%s\",\"amount\":12.50}".formatted(ORDER, CUSTOMER)));
        listener.onMessage(record(InboundMessages.VOID_PAYMENT, "{\"orderId\":\"%s\"}".formatted(ORDER)));
        listener.onMessage(record("com.ecommerce.payments.Refund", "{}"));

        verify(payments).authorize(ORDER, CUSTOMER, new BigDecimal("12.50"));
        verify(payments).voidPayment(ORDER);
    }

    @Test
    void skipsDuplicates() {
        when(inbox.firstDelivery(any())).thenReturn(false);

        listener.onMessage(record(InboundMessages.VOID_PAYMENT, "{\"orderId\":\"%s\"}".formatted(ORDER)));

        verifyNoInteractions(payments);
    }

    @Test
    void invalidOrConflictingCommandsAreNotRetried() {
        when(inbox.firstDelivery(any())).thenReturn(true);

        assertThatThrownBy(() -> listener.onMessage(record(InboundMessages.AUTHORIZE_PAYMENT,
                "{\"orderId\":\"%s\",\"customerId\":\"%s\",\"amount\":0}".formatted(ORDER, CUSTOMER))))
                .isInstanceOf(NonRetryableEventException.class).hasMessageContaining("amount");
        assertThatThrownBy(() -> listener.onMessage(new ConsumerRecord<>("t", 0, 0, "k", "{]")))
                .isInstanceOf(NonRetryableEventException.class);

        when(payments.authorize(any(), any(), any())).thenThrow(new ConflictException("PAYMENT_TERMS_CHANGED", "x"));
        assertThatThrownBy(() -> listener.onMessage(record(InboundMessages.AUTHORIZE_PAYMENT,
                "{\"orderId\":\"%s\",\"customerId\":\"%s\",\"amount\":1}".formatted(ORDER, CUSTOMER))))
                .isInstanceOf(NonRetryableEventException.class);
    }

    private static ConsumerRecord<String, String> record(String type, String data) {
        return new ConsumerRecord<>("payments.commands.v1", 0, 0, ORDER.toString(), """
                {"id":"%s","type":"%s","source":"/test","subject":"%s","time":"2026-12-05T12:00:00Z",
                 "dataVersion":1,"data":%s}""".formatted(UUID.randomUUID(), type, ORDER, data));
    }
}
