package com.ecommerce.paymentservice.event.incoming;

import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

import com.ecommerce.paymentservice.exception.ConflictException;
import com.ecommerce.paymentservice.service.PaymentService;
import jakarta.validation.Validation;
import java.math.BigDecimal;
import java.util.UUID;
import org.apache.kafka.clients.consumer.ConsumerRecord;
import org.junit.jupiter.api.Test;
import tools.jackson.databind.json.JsonMapper;

class PaymentCommandListenerTest {

    private static final UUID ORDER = UUID.randomUUID();
    private static final UUID CUSTOMER = UUID.randomUUID();

    private final IncomingEventReader parser = new IncomingEventReader(JsonMapper.builder().findAndAddModules().build(),
            Validation.buildDefaultValidatorFactory().getValidator());
    private final DuplicateEventFilter inbox = mock(DuplicateEventFilter.class);
    private final PaymentService paymentService = mock(PaymentService.class);
    private final PaymentCommandListener listener = new PaymentCommandListener(parser, inbox, paymentService);

    @Test
    void dispatchesAuthorizeAndVoid() {
        when(inbox.firstDelivery(any())).thenReturn(true);

        listener.onMessage(record(IncomingEventPayloads.AUTHORIZE_PAYMENT,
                "{\"orderId\":\"%s\",\"customerId\":\"%s\",\"amount\":12.50}".formatted(ORDER, CUSTOMER)));
        listener.onMessage(record(IncomingEventPayloads.VOID_PAYMENT, "{\"orderId\":\"%s\"}".formatted(ORDER)));
        listener.onMessage(record("com.ecommerce.payments.Refund", "{}"));

        verify(paymentService).authorizePayment(ORDER, CUSTOMER, new BigDecimal("12.50"));
        verify(paymentService).voidPayment(ORDER);
    }

    @Test
    void skipsDuplicates() {
        when(inbox.firstDelivery(any())).thenReturn(false);

        listener.onMessage(record(IncomingEventPayloads.VOID_PAYMENT, "{\"orderId\":\"%s\"}".formatted(ORDER)));

        verifyNoInteractions(paymentService);
    }

    @Test
    void invalidOrConflictingCommandsAreNotRetried() {
        when(inbox.firstDelivery(any())).thenReturn(true);

        assertThatThrownBy(() -> listener.onMessage(record(IncomingEventPayloads.AUTHORIZE_PAYMENT,
                "{\"orderId\":\"%s\",\"customerId\":\"%s\",\"amount\":0}".formatted(ORDER, CUSTOMER))))
                .isInstanceOf(BadEventException.class).hasMessageContaining("amount");
        assertThatThrownBy(() -> listener.onMessage(new ConsumerRecord<>("t", 0, 0, "k", "{]")))
                .isInstanceOf(BadEventException.class);

        when(paymentService.authorizePayment(any(), any(), any())).thenThrow(new ConflictException("PAYMENT_TERMS_CHANGED", "x"));
        assertThatThrownBy(() -> listener.onMessage(record(IncomingEventPayloads.AUTHORIZE_PAYMENT,
                "{\"orderId\":\"%s\",\"customerId\":\"%s\",\"amount\":1}".formatted(ORDER, CUSTOMER))))
                .isInstanceOf(BadEventException.class);
    }

    private static ConsumerRecord<String, String> record(String type, String data) {
        return new ConsumerRecord<>("payments.commands.v1", 0, 0, ORDER.toString(), """
                {"id":"%s","type":"%s","source":"/test","subject":"%s","time":"2026-12-05T12:00:00Z",
                 "dataVersion":1,"data":%s}""".formatted(UUID.randomUUID(), type, ORDER, data));
    }
}
