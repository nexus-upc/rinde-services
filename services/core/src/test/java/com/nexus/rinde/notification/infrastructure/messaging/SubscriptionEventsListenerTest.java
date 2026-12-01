package com.nexus.rinde.notification.infrastructure.messaging;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.datatype.jsr310.JavaTimeModule;
import com.nexus.rinde.notification.application.internal.commandservices.SubscriptionEmailNotificationService;
import com.nexus.rinde.notification.domain.model.valueobjects.PaymentReceiptNotice;
import com.nexus.rinde.notification.domain.model.valueobjects.SubscriptionExpiringNotice;
import java.nio.charset.StandardCharsets;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.amqp.AmqpRejectAndDontRequeueException;
import org.springframework.amqp.core.Message;
import org.springframework.amqp.core.MessageProperties;

class SubscriptionEventsListenerTest {

  private final SubscriptionEmailNotificationService service =
      mock(SubscriptionEmailNotificationService.class);
  private final SubscriptionEventsListener listener =
      new SubscriptionEventsListener(service, new ObjectMapper().registerModule(new JavaTimeModule()));

  @Test
  void readsTheExpiringNoticeByRoutingKey() {
    UUID eventId = UUID.randomUUID();
    listener.on(message("subscription.expiring", "{\"eventId\":\"" + eventId
        + "\",\"occurredAt\":\"2026-11-30T10:00:00Z\",\"tenantId\":\"" + UUID.randomUUID()
        + "\",\"subscriptionId\":\"" + UUID.randomUUID()
        + "\",\"expiresAt\":\"2026-12-27T05:00:00Z\"}"));

    var captor = ArgumentCaptor.forClass(SubscriptionExpiringNotice.class);
    verify(service).handle(captor.capture());
    assertThat(captor.getValue().eventId()).isEqualTo(eventId);
  }

  @Test
  void readsThePaymentReceiptByRoutingKey() {
    listener.on(message("subscription.payment-receipt", "{\"eventId\":\"" + UUID.randomUUID()
        + "\",\"occurredAt\":\"2026-11-30T10:00:00Z\",\"tenantId\":\"" + UUID.randomUUID()
        + "\",\"subscriptionId\":\"" + UUID.randomUUID() + "\",\"paymentId\":\"" + UUID.randomUUID()
        + "\",\"providerReference\":\"PAY-1\",\"amount\":149.90,"
        + "\"startsAt\":\"2026-11-27T05:00:00Z\",\"expiresAt\":\"2026-12-27T05:00:00Z\"}"));

    var captor = ArgumentCaptor.forClass(PaymentReceiptNotice.class);
    verify(service).handle(captor.capture());
    assertThat(captor.getValue().providerReference()).isEqualTo("PAY-1");
  }

  @Test
  void sendsAnInvalidNoticeToTheDeadQueue() {
    assertThatThrownBy(() -> listener.on(message("subscription.expiring", "no-es-json")))
        .isInstanceOf(AmqpRejectAndDontRequeueException.class);
    assertThatThrownBy(() -> listener.on(message("subscription.activated", "{}")))
        .isInstanceOf(AmqpRejectAndDontRequeueException.class);
    verify(service, never()).handle(any(SubscriptionExpiringNotice.class));
  }

  private static Message message(String routingKey, String json) {
    var properties = new MessageProperties();
    properties.setReceivedRoutingKey(routingKey);
    return new Message(json.getBytes(StandardCharsets.UTF_8), properties);
  }
}
