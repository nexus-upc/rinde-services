package com.nexus.rinde.settlement.interfaces.rest;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.nexus.rinde.settlement.infrastructure.messaging.SettlementTripMessaging;
import com.nexus.rinde.support.AbstractIntegrationTest;
import com.nexus.rinde.support.SettlementApi;
import java.math.BigDecimal;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.jdbc.core.JdbcTemplate;

/** Adelantos de viáticos: una sola moneda por viaje y suma en la liquidación al finalizar. */
class TripAdvanceIntegrationTest extends AbstractIntegrationTest {

  @Autowired private SettlementTripMessaging messaging;
  @Autowired private JdbcTemplate jdbc;

  @Test
  void aSecondAdvanceInAnotherCurrencyIsRejectedAndNotStored() throws Exception {
    UUID tenantId = UUID.randomUUID();
    UUID tripId = UUID.randomUUID();
    String token = tokens.issue(UUID.randomUUID(), tenantId, "ADMINISTRATOR", "ana@andes.pe");
    externalStubs.setTripStatus(tenantId, tripId, "SCHEDULED");
    var advances = new SettlementApi(mockMvc, objectMapper);

    advances
        .registerAdvance(token, tripId.toString(), new BigDecimal("100.00"), "PEN", "CASH")
        .andExpect(status().isCreated());
    advances
        .registerAdvance(token, tripId.toString(), new BigDecimal("50.00"), "USD", "TRANSFER")
        .andExpect(status().isConflict());

    assertThat(
            jdbc.queryForObject(
                "select count(*) from settlement.trip_advances where trip_id = ?",
                Long.class,
                tripId))
        .isEqualTo(1L);
  }

  @Test
  void advancesAreIncorporatedIntoTheSettlementWhenTheTripFinishes() throws Exception {
    UUID tenantId = UUID.randomUUID();
    UUID tripId = UUID.randomUUID();
    UUID driverId = UUID.randomUUID();
    String token = tokens.issue(UUID.randomUUID(), tenantId, "ADMINISTRATOR", "ana@andes.pe");
    externalStubs.setTripStatus(tenantId, tripId, "SCHEDULED");
    var advances = new SettlementApi(mockMvc, objectMapper);

    advances
        .registerAdvance(token, tripId.toString(), new BigDecimal("300.00"), "PEN", "CASH")
        .andExpect(status().isCreated());
    advances
        .registerAdvance(token, tripId.toString(), new BigDecimal("200.00"), "PEN", "TRANSFER")
        .andExpect(status().isCreated());

    messaging.receive(
        new SettlementTripMessaging.Event(UUID.randomUUID(), tenantId, tripId, driverId));

    assertThat(
            jdbc.queryForObject(
                "select advance_amount from settlement.settlements where trip_id = ?",
                BigDecimal.class,
                tripId))
        .isEqualByComparingTo("500.00");
    assertThat(
            jdbc.queryForObject(
                "select advance_currency from settlement.settlements where trip_id = ?",
                String.class,
                tripId))
        .isEqualTo("PEN");
  }
}
