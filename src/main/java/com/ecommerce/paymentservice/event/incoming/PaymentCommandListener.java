package com.ecommerce.paymentservice.event.incoming;

import com.ecommerce.paymentservice.event.KafkaTopics;
import com.ecommerce.paymentservice.event.incoming.IncomingEventPayloads.AuthorizePayment;
import com.ecommerce.paymentservice.event.incoming.IncomingEventPayloads.VoidPayment;
import com.ecommerce.paymentservice.exception.ConflictException;
import com.ecommerce.paymentservice.service.PaymentService;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.apache.kafka.clients.consumer.ConsumerRecord;
import org.springframework.kafka.annotation.KafkaListener;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

/**
 * Handles the checkout saga's commands on {@code payments.commands.v1}. The inbox entry, the
 * payment record and the reply commit in one transaction.
 */
@Component
@RequiredArgsConstructor
@Slf4j
public class PaymentCommandListener {

    private final IncomingEventReader parser;
    private final DuplicateEventFilter inbox;
    private final PaymentService paymentService;

    /**
     * Handles one command.
     *
     * @param record the Kafka record
     */
    @KafkaListener(id = "payment-commands", topics = KafkaTopics.PAYMENT_COMMANDS)
    @Transactional
    public void onMessage(ConsumerRecord<String, String> record) {
        IncomingEvent event = parser.envelope(record.value());
        if (!inbox.firstDelivery(event)) {
            return;
        }
        try {
            switch (event.type()) {
                case IncomingEventPayloads.AUTHORIZE_PAYMENT -> {
                    AuthorizePayment command = parser.data(event, AuthorizePayment.class);
                    paymentService.authorizePayment(command.orderId(), command.customerId(), command.amount());
                }
                case IncomingEventPayloads.VOID_PAYMENT -> paymentService.voidPayment(parser.data(event, VoidPayment.class).orderId());
                default -> log.warn("Ignoring unknown command type {}", event.type());
            }
        } catch (ConflictException exception) {
            throw new BadEventException(exception.getMessage(), exception);
        }
    }
}
