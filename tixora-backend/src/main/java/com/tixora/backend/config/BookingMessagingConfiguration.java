package com.tixora.backend.config;

import org.springframework.amqp.core.BindingBuilder;
import org.springframework.amqp.core.Declarables;
import org.springframework.amqp.core.DirectExchange;
import org.springframework.amqp.core.QueueBuilder;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

@Configuration
public class BookingMessagingConfiguration {
    public static final String EXCHANGE = "tixora.booking";
    public static final String ROUTING_KEY = "booking.confirmed";
    public static final String QUEUE = "tixora.booking.notifications";
    public static final String DEAD_LETTER_EXCHANGE = "tixora.booking.dlx";
    public static final String DEAD_LETTER_KEY = "booking.notification.failed";
    public static final String DEAD_LETTER_QUEUE = "tixora.booking.notifications.dlq";

    @Bean
    Declarables bookingTopology() {
        var exchange = new DirectExchange(EXCHANGE);
        var deadLetterExchange = new DirectExchange(DEAD_LETTER_EXCHANGE);
        var queue = QueueBuilder.durable(QUEUE)
                .deadLetterExchange(DEAD_LETTER_EXCHANGE)
                .deadLetterRoutingKey(DEAD_LETTER_KEY)
                .build();
        var deadLetterQueue = QueueBuilder.durable(DEAD_LETTER_QUEUE).build();
        return new Declarables(exchange, deadLetterExchange, queue, deadLetterQueue,
                BindingBuilder.bind(queue).to(exchange).with(ROUTING_KEY),
                BindingBuilder.bind(deadLetterQueue).to(deadLetterExchange).with(DEAD_LETTER_KEY));
    }
}
