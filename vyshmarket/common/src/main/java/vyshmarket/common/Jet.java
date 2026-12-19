package vyshmarket.common;

import io.nats.client.Connection;
import io.nats.client.JetStream;
import io.nats.client.JetStreamManagement;
import io.nats.client.JetStreamSubscription;
import io.nats.client.Message;
import io.nats.client.Nats;
import io.nats.client.Options;
import io.nats.client.PublishOptions;
import io.nats.client.PushSubscribeOptions;
import io.nats.client.api.AckPolicy;
import io.nats.client.api.ConsumerConfiguration;
import io.nats.client.api.DeliverPolicy;
import io.nats.client.api.RetentionPolicy;
import io.nats.client.api.StorageType;
import io.nats.client.api.StreamConfiguration;

import java.io.IOException;
import java.time.Duration;

public final class Jet {

    public static final String STREAM = "MARKET";
    public static final String ORDER_PAYMENT = "payments.order";
    public static final String PAYMENT_RESULT = "orders.payment";

    private Jet() {
    }

    public static Connection connect(String url) throws InterruptedException {
        Options options = new Options.Builder().server(url).maxReconnects(-1).build();
        IOException lastError = null;
        for (int attempt = 1; attempt <= 60; attempt++) {
            try {
                return Nats.connect(options);
            } catch (IOException e) {
                lastError = e;
                System.out.println("NATS пока недоступен (" + url + "), попытка " + attempt + "/60");
                Thread.sleep(1000);
            }
        }
        throw new IllegalStateException("Не удалось подключиться к NATS: " + lastError);
    }

    public static void ensureStream(Connection connection) throws Exception {
        JetStreamManagement jsm = connection.jetStreamManagement();
        StreamConfiguration config = StreamConfiguration.builder()
                .name(STREAM)
                .subjects(ORDER_PAYMENT, PAYMENT_RESULT)
                .storageType(StorageType.File)
                .retentionPolicy(RetentionPolicy.Limits)
                .duplicateWindow(Duration.ofHours(24))
                .build();
        jsm.addStream(config);
    }

    public static void publish(JetStream js, String subject, String eventId, String payload) throws Exception {
        PublishOptions options = PublishOptions.builder()
                .stream(STREAM)
                .messageId(eventId)
                .build();
        js.publish(subject, payload.getBytes(java.nio.charset.StandardCharsets.UTF_8), options);
    }

    @FunctionalInterface
    public interface MessageHandler {
        void handle(Message message) throws Exception;
    }

    public static void startConsumer(Connection connection, String subject, String durable, MessageHandler handler)
            throws Exception {
        ConsumerConfiguration consumer = ConsumerConfiguration.builder()
                .durable(durable)
                .ackPolicy(AckPolicy.Explicit)
                .ackWait(Duration.ofSeconds(10))
                .deliverPolicy(DeliverPolicy.All)
                .build();
        PushSubscribeOptions options = PushSubscribeOptions.builder()
                .stream(STREAM)
                .configuration(consumer)
                .build();
        JetStreamSubscription subscription = connection.jetStream().subscribe(subject, options);
        Thread thread = new Thread(() -> {
            try {
                while (!Thread.currentThread().isInterrupted()) {
                    Message message = subscription.nextMessage(Duration.ofSeconds(1));
                    if (message != null) {
                        try {
                            handler.handle(message);
                            message.ack();
                        } catch (Exception e) {
                            System.err.println(durable + ": сообщение будет доставлено повторно: " + e.getMessage());
                        }
                    }
                }
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
            }
        }, durable);
        thread.setDaemon(true);
        thread.start();
    }
}
