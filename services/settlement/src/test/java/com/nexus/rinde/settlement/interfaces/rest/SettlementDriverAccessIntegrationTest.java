package com.nexus.rinde.settlement.interfaces.rest;

import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.nexus.rinde.settlement.infrastructure.messaging.SettlementTripMessaging;
import com.nexus.rinde.support.AbstractIntegrationTest;
import com.nexus.rinde.support.SettlementApi;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.jdbc.core.JdbcTemplate;

/**
 * Un conductor solo puede consultar liquidaciones y adelantos del viaje que le fue asignado; las
 * consultas de viajes ajenos devuelven 404.
 */
class SettlementDriverAccessIntegrationTest extends AbstractIntegrationTest {

  @Autowired private SettlementTripMessaging messaging;
  @Autowired private JdbcTemplate jdbc;

  // ── Por identificador de liquidación (US25) ──────────────────────────────────

  @Test
  void driverCanQueryOwnSettlementById() throws Exception {
    UUID tenantId = UUID.randomUUID();
    UUID tripId = UUID.randomUUID();
    UUID userId = UUID.randomUUID();
    UUID driverId = UUID.randomUUID();

    externalStubs.setTripDriver(tenantId, tripId, driverId);
    externalStubs.setDriverForUser(tenantId, userId, driverId);
    messaging.receive(
        new SettlementTripMessaging.Event(UUID.randomUUID(), tenantId, tripId, driverId));

    String settlementId =
        jdbc.queryForObject(
            "select id from settlement.settlements where trip_id = ?", String.class, tripId);
    String token = tokens.issue(userId, tenantId, "DRIVER", "conductor@empresa.pe");

    new SettlementApi(mockMvc, objectMapper).getById(token, settlementId)
        .andExpect(status().isOk());
  }

  @Test
  void driverCannotQueryAnotherDriversSettlementById() throws Exception {
    UUID tenantId = UUID.randomUUID();
    UUID tripId = UUID.randomUUID();
    UUID assignedDriverId = UUID.randomUUID();
    UUID foreignUserId = UUID.randomUUID();
    UUID foreignDriverId = UUID.randomUUID();

    externalStubs.setTripDriver(tenantId, tripId, assignedDriverId);
    externalStubs.setDriverForUser(tenantId, foreignUserId, foreignDriverId);
    messaging.receive(
        new SettlementTripMessaging.Event(UUID.randomUUID(), tenantId, tripId, assignedDriverId));

    String settlementId =
        jdbc.queryForObject(
            "select id from settlement.settlements where trip_id = ?", String.class, tripId);
    String token = tokens.issue(foreignUserId, tenantId, "DRIVER", "otro@empresa.pe");

    new SettlementApi(mockMvc, objectMapper).getById(token, settlementId)
        .andExpect(status().isNotFound());
  }

  // ── Por identificador de viaje (US28) ───────────────────────────────────────

  @Test
  void driverCanQueryOwnSettlementByTripId() throws Exception {
    UUID tenantId = UUID.randomUUID();
    UUID tripId = UUID.randomUUID();
    UUID userId = UUID.randomUUID();
    UUID driverId = UUID.randomUUID();

    externalStubs.setTripDriver(tenantId, tripId, driverId);
    externalStubs.setDriverForUser(tenantId, userId, driverId);
    messaging.receive(
        new SettlementTripMessaging.Event(UUID.randomUUID(), tenantId, tripId, driverId));

    String token = tokens.issue(userId, tenantId, "DRIVER", "conductor@empresa.pe");

    new SettlementApi(mockMvc, objectMapper).getByTrip(token, tripId.toString())
        .andExpect(status().isOk());
  }

  @Test
  void driverCannotQueryAnotherDriversSettlementByTripId() throws Exception {
    UUID tenantId = UUID.randomUUID();
    UUID tripId = UUID.randomUUID();
    UUID assignedDriverId = UUID.randomUUID();
    UUID foreignUserId = UUID.randomUUID();
    UUID foreignDriverId = UUID.randomUUID();

    externalStubs.setTripDriver(tenantId, tripId, assignedDriverId);
    externalStubs.setDriverForUser(tenantId, foreignUserId, foreignDriverId);
    messaging.receive(
        new SettlementTripMessaging.Event(UUID.randomUUID(), tenantId, tripId, assignedDriverId));

    String token = tokens.issue(foreignUserId, tenantId, "DRIVER", "otro@empresa.pe");

    new SettlementApi(mockMvc, objectMapper).getByTrip(token, tripId.toString())
        .andExpect(status().isNotFound());
  }

  // ── Adelantos (US35) ─────────────────────────────────────────────────────────

  @Test
  void driverCanQueryOwnTripAdvances() throws Exception {
    UUID tenantId = UUID.randomUUID();
    UUID tripId = UUID.randomUUID();
    UUID userId = UUID.randomUUID();
    UUID driverId = UUID.randomUUID();

    externalStubs.setTripDriver(tenantId, tripId, driverId);
    externalStubs.setDriverForUser(tenantId, userId, driverId);

    String token = tokens.issue(userId, tenantId, "DRIVER", "conductor@empresa.pe");

    new SettlementApi(mockMvc, objectMapper).listAdvances(token, tripId.toString())
        .andExpect(status().isOk());
  }

  @Test
  void driverCannotQueryAnotherDriversTripAdvances() throws Exception {
    UUID tenantId = UUID.randomUUID();
    UUID tripId = UUID.randomUUID();
    UUID assignedDriverId = UUID.randomUUID();
    UUID foreignUserId = UUID.randomUUID();
    UUID foreignDriverId = UUID.randomUUID();

    externalStubs.setTripDriver(tenantId, tripId, assignedDriverId);
    externalStubs.setDriverForUser(tenantId, foreignUserId, foreignDriverId);

    String token = tokens.issue(foreignUserId, tenantId, "DRIVER", "otro@empresa.pe");

    new SettlementApi(mockMvc, objectMapper).listAdvances(token, tripId.toString())
        .andExpect(status().isNotFound());
  }
}
