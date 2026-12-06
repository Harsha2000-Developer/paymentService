package com.ecommerce.paymentservice.integration;

import static org.assertj.core.api.Assertions.assertThat;
import static org.awaitility.Awaitility.await;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.jwt;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.ecommerce.paymentservice.events.PaymentEvents;
import com.ecommerce.paymentservice.messaging.InboundMessages;
import com.ecommerce.paymentservice.events.Topics;
import java.time.Duration;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentLinkedQueue;
import org.apache.kafka.clients.consumer.ConsumerConfig;
import org.apache.kafka.clients.consumer.ConsumerRecord;
import org.apache.kafka.clients.consumer.KafkaConsumer;
import org.apache.kafka.common.serialization.StringDeserializer;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.TestInstance;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.annotation.Import;
import org.springframework.kafka.core.KafkaAdmin;
import org.springframework.kafka.core.KafkaTemplate;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.oauth2.jwt.JwtDecoder;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;
import org.testcontainers.junit.jupiter.Testcontainers;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/**
 * The payment side of the checkout saga against real Postgres and Kafka: commands are answered
 * on {@code payments.v1}, duplicates are ignored and poison messages end up in the dead-letter topic.
 */
@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("test")
@Import(TestcontainersConfiguration.class)
@Testcontainers(disabledWithoutDocker = true)
@TestInstance(TestInstance.Lifecycle.PER_CLASS)
class PaymentSagaIntegrationTest {

    @Autowired
    private MockMvc mvc;
    @Autowired
    private KafkaTemplate<String, String> kafka;
    @Autowired
    private KafkaAdmin kafkaAdmin;
    @Autowired
    private JsonMapper json;
    @MockitoBean
    private JwtDecoder jwtDecoder;

    private final ConcurrentLinkedQueue<ConsumerRecord<String, String>> received = new ConcurrentLinkedQueue<>();
    private KafkaConsumer<String, String> consumer;
    private Thread poller;
    private volatile boolean polling = true;

    @BeforeAll
    void startReading() {
        consumer = new KafkaConsumer<>(Map.of(
                ConsumerConfig.BOOTSTRAP_SERVERS_CONFIG, kafkaAdmin.getConfigurationProperties().get("bootstrap.servers"),
                ConsumerConfig.GROUP_ID_CONFIG, "test-" + UUID.randomUUID(),
                ConsumerConfig.AUTO_OFFSET_RESET_CONFIG, "earliest"), new StringDeserializer(), new StringDeserializer());
        consumer.subscribe(List.of(Topics.PAYMENTS,
                Topics.deadLetter(Topics.PAYMENT_COMMANDS, "paymentservice")));
        poller = Thread.ofVirtual().start(() -> {
            while (polling) {
                consumer.poll(Duration.ofMillis(200)).forEach(received::add);
            }
            consumer.close();
        });
    }

    @AfterAll
    void stopReading() throws InterruptedException {
        polling = false;
        poller.join(5000);
    }

    @Test
    void authorizesDeclinesAndVoidsThroughKafka() throws Exception {
        UUID approved = UUID.randomUUID();
        UUID customer = UUID.randomUUID();
        String authorize = "{\"orderId\":\"%s\",\"customerId\":\"%s\",\"amount\":%s}";
        UUID commandId = publish(Topics.PAYMENT_COMMANDS, approved, InboundMessages.AUTHORIZE_PAYMENT,
                authorize.formatted(approved, customer, "49.98"));
        assertThat(reply(approved, PaymentEvents.AUTHORIZED).get("data").get("amount").decimalValue())
                .isEqualByComparingTo("49.98");

        // Redelivery of the same command is skipped.
        publishWithId(commandId, Topics.PAYMENT_COMMANDS, approved, InboundMessages.AUTHORIZE_PAYMENT,
                authorize.formatted(approved, customer, "49.98"));

        UUID tooExpensive = UUID.randomUUID();
        publish(Topics.PAYMENT_COMMANDS, tooExpensive, InboundMessages.AUTHORIZE_PAYMENT,
                authorize.formatted(tooExpensive, customer, "9999.00"));
        assertThat(reply(tooExpensive, PaymentEvents.DECLINED).get("data").get("reason").asString())
                .isEqualTo("LIMIT_EXCEEDED");

        publish(Topics.PAYMENT_COMMANDS, approved, InboundMessages.VOID_PAYMENT,
                "{\"orderId\":\"%s\"}".formatted(approved));
        assertThat(reply(approved, PaymentEvents.VOIDED)).isNotNull();

        mvc.perform(get("/api/v1/payments/" + approved).with(admin()))
                .andExpect(jsonPath("$.status").value("VOIDED"));
        assertThat(received.stream().filter(record -> record.key().equals(approved.toString())
                && record.topic().equals(Topics.PAYMENTS)).count()).isEqualTo(2);
    }

    @Test
    void poisonMessagesGoToTheDeadLetterTopic() {
        UUID order = UUID.randomUUID();
        kafka.send(Topics.PAYMENT_COMMANDS, order.toString(), "this is not json");

        await().atMost(Duration.ofSeconds(30)).until(() -> received.stream().anyMatch(record ->
                record.topic().endsWith(".dlt") && order.toString().equals(record.key())));
    }

    private UUID publish(String topic, UUID key, String type, String data) {
        return publishWithId(UUID.randomUUID(), topic, key, type, data);
    }

    private UUID publishWithId(UUID id, String topic, UUID key, String type, String data) {
        String value = """
                {"id":"%s","type":"%s","source":"/test","subject":"%s","time":"2026-12-05T12:00:00Z",
                 "dataVersion":1,"data":%s}""".formatted(id, type, key, data);
        kafka.send(topic, key.toString(), value).join();
        return id;
    }

    private JsonNode reply(UUID order, String type) {
        return await().atMost(Duration.ofSeconds(30)).until(() -> received.stream()
                .filter(record -> record.topic().equals(Topics.PAYMENTS) && order.toString().equals(record.key()))
                .map(record -> json.readTree(record.value()))
                .filter(event -> type.equals(event.get("type").asString()))
                .findFirst().orElse(null), java.util.Objects::nonNull);
    }

    private static org.springframework.test.web.servlet.request.RequestPostProcessor admin() {
        return jwt().authorities(new SimpleGrantedAuthority("ROLE_ADMIN"));
    }
}
