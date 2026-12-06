package com.ecommerce.paymentservice.messaging;

import com.ecommerce.paymentservice.domain.ConflictException;
import com.ecommerce.paymentservice.domain.PaymentService;
import com.ecommerce.paymentservice.events.Topics;
import com.ecommerce.paymentservice.messaging.InboundMessages.AuthorizePayment;
import com.ecommerce.paymentservice.messaging.InboundMessages.VoidPayment;
import org.apache.kafka.clients.consumer.ConsumerRecord;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.kafka.annotation.KafkaListener;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

/**
 * Handles the checkout saga's commands on {@code payments.commands.v1}. The inbox entry, the
 * payment record and the reply commit in one transaction.
 */
@Component
public class PaymentCommandListener {

    private static final Logger log = LoggerFactory.getLogger(PaymentCommandListener.class);

    private final EventParser parser;
    private final Inbox inbox;
    private final PaymentService payments;

    /**
     * Creates the listener.
     *
     * @param parser reads envelopes and payloads
     * @param inbox drops duplicates
     * @param payments payment rules
     */
    public PaymentCommandListener(EventParser parser, Inbox inbox, PaymentService payments) {
        this.parser = parser;
        this.inbox = inbox;
        this.payments = payments;
    }

    /**
     * Handles one command.
     *
     * @param record the Kafka record
     */
    @KafkaListener(id = "payment-commands", topics = Topics.PAYMENT_COMMANDS)
    @Transactional
    public void onMessage(ConsumerRecord<String, String> record) {
        IncomingEvent event = parser.envelope(record.value());
        if (!inbox.firstDelivery(event)) {
            return;
        }
        try {
            switch (event.type()) {
                case InboundMessages.AUTHORIZE_PAYMENT -> {
                    AuthorizePayment command = parser.data(event, AuthorizePayment.class);
                    payments.authorize(command.orderId(), command.customerId(), command.amount());
                }
                case InboundMessages.VOID_PAYMENT -> payments.voidPayment(parser.data(event, VoidPayment.class).orderId());
                default -> log.warn("Ignoring unknown command type {}", event.type());
            }
        } catch (ConflictException exception) {
            throw new NonRetryableEventException(exception.getMessage(), exception);
        }
    }
}
