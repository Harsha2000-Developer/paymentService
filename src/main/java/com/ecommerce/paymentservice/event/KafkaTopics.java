package com.ecommerce.paymentservice.event;

/** Kafka topic names used by this service. */
public final class KafkaTopics {

    /** Payment commands from the checkout saga, keyed by order ID. Consumed. */
    public static final String PAYMENT_COMMANDS = "payments.commands.v1";
    /** Replies to payment commands, keyed by order ID. Published. */
    public static final String PAYMENTS = "payments.v1";

    private KafkaTopics() {}

    /**
     * Name of the dead-letter topic for a consumed topic.
     *
     * @param topic consumed topic
     * @param service this service's name
     * @return for example {@code payments.commands.v1.paymentservice.dlt}
     */
    public static String deadLetter(String topic, String service) {
        return topic + "." + service + ".dlt";
    }
}
