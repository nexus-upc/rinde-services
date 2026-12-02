package com.nexus.rinde.settlement.interfaces.acl;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.nexus.rinde.settlement.infrastructure.messaging.SettlementTripMessaging;
import com.nexus.rinde.support.AbstractIntegrationTest;
import com.nexus.rinde.support.SettlementApi;
import java.math.BigDecimal;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;

/** Verifica que la fachada de Settlement expone correctamente el resumen a otros contextos. */
class SettlementContextFacadeImplTest extends AbstractIntegrationTest {

  @Autowired private SettlementContextFacade facade;
  @Autowired private SettlementTripMessaging messaging;

  @Test
  void findByTripIdAndTenantId_returnsEmptyWhenNoSettlement() {
    assertThat(facade.findByTripIdAndTenantId(UUID.randomUUID(), UUID.randomUUID())).isEmpty();
  }

  @Test
  void findByTripIdAndTenantId_returnsSummaryWithOpenStatusWhenSettlementExists() {
    UUID tenantId = UUID.randomUUID();
    UUID tripId = UUID.randomUUID();
    messaging.receive(
        new SettlementTripMessaging.Event(UUID.randomUUID(), tenantId, tripId, UUID.randomUUID()));

    var summary = facade.findByTripIdAndTenantId(tripId, tenantId);

    assertThat(summary).isPresent();
    assertThat(summary.get().status()).isEqualTo("OPEN");
    assertThat(summary.get().id()).isNotNull();
  }

  @Test
  void findLatestAdvanceDeliveryMethod_returnsEmptyWhenNoAdvances() {
    assertThat(facade.findLatestAdvanceDeliveryMethod(UUID.randomUUID(), UUID.randomUUID()))
        .isEmpty();
  }

  @Test
  void findLatestAdvanceDeliveryMethod_returnsLastRegisteredMethod() throws Exception {
    UUID tenantId = UUID.randomUUID();
    UUID tripId = UUID.randomUUID();
    String token = tokens.issue(UUID.randomUUID(), tenantId, "ADMINISTRATOR", "ana@andes.pe");
    externalStubs.setTripStatus(tenantId, tripId, "SCHEDULED");
    var advances = new SettlementApi(mockMvc, objectMapper);

    advances
        .registerAdvance(token, tripId.toString(), new BigDecimal("100.00"), "PEN", "CASH")
        .andExpect(status().isCreated());
    advances
        .registerAdvance(token, tripId.toString(), new BigDecimal("200.00"), "PEN", "TRANSFER")
        .andExpect(status().isCreated());

    assertThat(facade.findLatestAdvanceDeliveryMethod(tripId, tenantId)).hasValue("TRANSFER");
  }

  @Test
  void countOpenByTenantId_countsOnlySettlementsForThatTenant() {
    UUID tenantId = UUID.randomUUID();
    messaging.receive(
        new SettlementTripMessaging.Event(
            UUID.randomUUID(), tenantId, UUID.randomUUID(), UUID.randomUUID()));
    messaging.receive(
        new SettlementTripMessaging.Event(
            UUID.randomUUID(), tenantId, UUID.randomUUID(), UUID.randomUUID()));
    // Another tenant's settlement — must not be counted
    messaging.receive(
        new SettlementTripMessaging.Event(
            UUID.randomUUID(), UUID.randomUUID(), UUID.randomUUID(), UUID.randomUUID()));

    assertThat(facade.countOpenByTenantId(tenantId)).isEqualTo(2L);
  }
}
