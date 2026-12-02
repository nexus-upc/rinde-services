package com.nexus.rinde.acceptance;

import static org.assertj.core.api.Assertions.assertThat;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.nexus.rinde.notification.infrastructure.messaging.SubscriptionEventsListener;
import com.nexus.rinde.notification.infrastructure.persistence.jpa.entities.EmailOutboxEntry;
import com.nexus.rinde.notification.infrastructure.persistence.jpa.repositories.EmailOutboxRepository;
import io.cucumber.java.es.Cuando;
import io.cucumber.java.es.Dado;
import io.cucumber.java.es.Entonces;
import io.cucumber.java.es.Y;
import java.time.Instant;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.springframework.amqp.core.Message;
import org.springframework.amqp.core.MessageProperties;

/** Pasos BDD de los avisos de suscripción que llegan por RabbitMQ y salen por correo simulado. */
public class SubscriptionNoticeSteps {

  private final ScenarioContext context;
  private final SubscriptionEventsListener listener;
  private final EmailOutboxRepository outbox;
  private final ObjectMapper mapper;
  private Message lastMessage;

  public SubscriptionNoticeSteps(
      ScenarioContext context,
      SubscriptionEventsListener listener,
      EmailOutboxRepository outbox,
      ObjectMapper mapper) {
    this.context = context;
    this.listener = listener;
    this.outbox = outbox;
    this.mapper = mapper;
  }

  @Cuando("llega el aviso de vencimiento de la suscripción con fecha {string}")
  public void anExpiringNoticeArrives(String expiresAt) throws Exception {
    Map<String, Object> body = base();
    body.put("expiresAt", expiresAt);
    deliver(SubscriptionEventsListener.EXPIRING_KEY, body);
  }

  @Dado("que llegó el comprobante del pago {string} por {string}")
  public void aReceiptArrived(String reference, String amount) throws Exception {
    aReceiptArrives(reference, amount);
  }

  @Cuando("llega el comprobante del pago {string} por {string}")
  public void aReceiptArrives(String reference, String amount) throws Exception {
    Map<String, Object> body = base();
    body.put("paymentId", UUID.randomUUID().toString());
    body.put("providerReference", reference);
    body.put("amount", amount);
    body.put("startsAt", "2026-11-27T05:00:00Z");
    body.put("expiresAt", "2026-12-27T05:00:00Z");
    deliver(SubscriptionEventsListener.PAYMENT_RECEIPT_KEY, body);
  }

  @Cuando("llega nuevamente el mismo comprobante")
  public void theSameReceiptArrivesAgain() {
    listener.on(lastMessage);
  }

  @Entonces("el administrador {string} tiene {int} correos de suscripción")
  public void theAdministratorHasEmails(String email, int count) {
    assertThat(emails()).hasSize(count).allMatch(e -> e.getRecipientEmail().equals(email));
  }

  @Y("el último correo de suscripción tiene el asunto {string}")
  public void theLastEmailHasSubject(String subject) {
    assertThat(last().getSubject()).isEqualTo(subject);
  }

  @Y("el último correo de suscripción menciona {string}")
  public void theLastEmailMentions(String text) {
    assertThat(last().getBody()).contains(text);
  }

  private Map<String, Object> base() {
    Map<String, Object> body = new LinkedHashMap<>();
    body.put("eventId", UUID.randomUUID().toString());
    body.put("occurredAt", Instant.now().toString());
    body.put("tenantId", context.currentTenantId());
    body.put("subscriptionId", UUID.randomUUID().toString());
    return body;
  }

  private void deliver(String routingKey, Map<String, Object> body) throws Exception {
    var properties = new MessageProperties();
    properties.setReceivedRoutingKey(routingKey);
    properties.setContentType(MessageProperties.CONTENT_TYPE_JSON);
    lastMessage = new Message(mapper.writeValueAsBytes(body), properties);
    listener.on(lastMessage);
  }

  private List<EmailOutboxEntry> emails() {
    UUID tenantId = UUID.fromString(context.currentTenantId());
    return outbox.findAll().stream().filter(e -> e.getTenantId().equals(tenantId)).toList();
  }

  private EmailOutboxEntry last() {
    return emails().stream().max(Comparator.comparing(EmailOutboxEntry::getCreatedAt)).orElseThrow();
  }
}
