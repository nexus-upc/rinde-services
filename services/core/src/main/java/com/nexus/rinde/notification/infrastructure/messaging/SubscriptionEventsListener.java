package com.nexus.rinde.notification.infrastructure.messaging;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.nexus.rinde.notification.application.internal.commandservices.SubscriptionEmailNotificationService;
import com.nexus.rinde.notification.domain.model.valueobjects.PaymentReceiptNotice;
import com.nexus.rinde.notification.domain.model.valueobjects.SubscriptionExpiringNotice;
import java.io.IOException;
import org.springframework.amqp.AmqpRejectAndDontRequeueException;
import org.springframework.amqp.core.BindingBuilder;
import org.springframework.amqp.core.Declarables;
import org.springframework.amqp.core.DirectExchange;
import org.springframework.amqp.core.Message;
import org.springframework.amqp.core.QueueBuilder;
import org.springframework.amqp.core.TopicExchange;
import org.springframework.amqp.rabbit.annotation.RabbitListener;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.stereotype.Component;

/**
 * Recibe los avisos de vencimiento y los comprobantes que publica Subscription. El correo se encola
 * una sola vez por eventId, así que una entrega repetida no duplica el aviso.
 */
@Component
public class SubscriptionEventsListener {

  public static final String EXPIRING_KEY = "subscription.expiring";
  public static final String PAYMENT_RECEIPT_KEY = "subscription.payment-receipt";

  private final SubscriptionEmailNotificationService service;
  private final ObjectMapper mapper;

  public SubscriptionEventsListener(
      SubscriptionEmailNotificationService service, ObjectMapper mapper) {
    this.service = service;
    this.mapper = mapper;
  }

  // Ambas claves llegan a una sola cola; la routing key decide qué aviso se lee.
  @RabbitListener(
      queues =
          "${rinde.messaging.notification.subscription-queue:notification.subscription-events}")
  public void on(Message message) {
    String routingKey = message.getMessageProperties().getReceivedRoutingKey();
    try {
      if (EXPIRING_KEY.equals(routingKey)) {
        service.handle(mapper.readValue(message.getBody(), SubscriptionExpiringNotice.class));
      } else if (PAYMENT_RECEIPT_KEY.equals(routingKey)) {
        service.handle(mapper.readValue(message.getBody(), PaymentReceiptNotice.class));
      } else {
        throw new AmqpRejectAndDontRequeueException(
            "Aviso de suscripción no reconocido: " + routingKey);
      }
    } catch (IOException ex) {
      throw new AmqpRejectAndDontRequeueException("El aviso de suscripción no es válido.", ex);
    }
  }

  @Configuration
  public static class Topology {

    @Bean
    public Declarables notificationSubscriptionBindings(
        @Value("${rinde.messaging.exchange:rinde.events}") String exchange,
        @Value(
                "${rinde.messaging.notification.subscription-queue:notification.subscription-events}")
            String name) {
      var topic = new TopicExchange(exchange, true, false);
      var dead = new DirectExchange(RabbitMessagingConfiguration.DEAD_EXCHANGE, true, false);
      var queue =
          QueueBuilder.durable(name)
              .deadLetterExchange(RabbitMessagingConfiguration.DEAD_EXCHANGE)
              .deadLetterRoutingKey(name)
              .build();
      var deadQueue = QueueBuilder.durable(name + ".dead").build();
      return new Declarables(
          queue,
          deadQueue,
          BindingBuilder.bind(queue).to(topic).with(EXPIRING_KEY),
          BindingBuilder.bind(queue).to(topic).with(PAYMENT_RECEIPT_KEY),
          BindingBuilder.bind(deadQueue).to(dead).with(name));
    }
  }
}
