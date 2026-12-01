package com.nexus.rinde.settlement.interfaces.rest;

import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.nexus.rinde.settlement.infrastructure.messaging.SettlementTripMessaging;
import com.nexus.rinde.support.AbstractIntegrationTest;
import com.nexus.rinde.support.SettlementApi;
import java.math.BigDecimal;
import java.util.UUID;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;

/**
 * Comprueba que el conductor solo consulta liquidación y adelantos de viajes asignados a su ficha
 * en Fleet, incluso cuando driverId de Fleet difiere de userId de IAM.
 */
class SettlementDriverAccessIntegrationTest extends AbstractIntegrationTest {

  @Autowired private SettlementTripMessaging messaging;

  @Test
  @DisplayName("El conductor ve solo su viaje resolviendo driverId en Fleet; otro conductor recibe 404")
  void driverQueriesOwnTripViaFleetIdWhileOtherDriverGets404() throws Exception {
    UUID tenantId = UUID.randomUUID();
    String adminToken =
        tokens.issue(UUID.randomUUID(), tenantId, "ADMINISTRATOR", "ana@andes.pe");
    String opsToken =
        tokens.issue(UUID.randomUUID(), tenantId, "OPERATIONS_MANAGER", "ops@andes.pe");

    UUID driverUserId = UUID.randomUUID();
    UUID fleetDriverId = UUID.randomUUID();
    externalStubs.setDriverForUser(tenantId, driverUserId, fleetDriverId);
    String driverToken = tokens.issue(driverUserId, tenantId, "DRIVER", "luis@andes.pe");

    UUID otherDriverUserId = UUID.randomUUID();
    externalStubs.setDriverForUser(tenantId, otherDriverUserId, UUID.randomUUID());
    String otherDriverToken =
        tokens.issue(otherDriverUserId, tenantId, "DRIVER", "marta@andes.pe");

    // Usuario conductor sin ficha en Fleet: el stub por defecto responde 404.
    String unlinkedDriverToken =
        tokens.issue(UUID.randomUUID(), tenantId, "DRIVER", "sinficha@andes.pe");

    UUID tripId = UUID.randomUUID();
    externalStubs.setTripStatus(tenantId, tripId, "SCHEDULED");
    externalStubs.setTripDriver(tenantId, tripId, fleetDriverId);

    var settlementApi = new SettlementApi(mockMvc, objectMapper);
    settlementApi
        .registerAdvance(adminToken, tripId.toString(), new BigDecimal("250.00"), "PEN", "CASH")
        .andExpect(status().isCreated());

    externalStubs.setTripStatus(tenantId, tripId, "FINISHED");
    messaging.receive(
        new SettlementTripMessaging.Event(UUID.randomUUID(), tenantId, tripId, fleetDriverId));

    String settlementBody =
        settlementApi
            .getByTrip(driverToken, tripId.toString())
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.tripId").value(tripId.toString()))
            .andReturn()
            .getResponse()
            .getContentAsString();
    String settlementId = objectMapper.readTree(settlementBody).get("id").asText();

    settlementApi
        .getById(driverToken, settlementId)
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.tripId").value(tripId.toString()));
    settlementApi
        .listAdvances(driverToken, tripId.toString())
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.length()").value(1));

    settlementApi.getByTrip(opsToken, tripId.toString()).andExpect(status().isOk());
    settlementApi.getById(opsToken, settlementId).andExpect(status().isOk());
    settlementApi
        .listAdvances(opsToken, tripId.toString())
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.length()").value(1));

    for (String token : new String[] {otherDriverToken, unlinkedDriverToken}) {
      settlementApi
          .getByTrip(token, tripId.toString())
          .andExpect(status().isNotFound())
          .andExpect(jsonPath("$.detail").value("El viaje no existe."));
      settlementApi
          .getById(token, settlementId)
          .andExpect(status().isNotFound())
          .andExpect(jsonPath("$.detail").value("La liquidación no existe."));
      settlementApi
          .listAdvances(token, tripId.toString())
          .andExpect(status().isNotFound())
          .andExpect(jsonPath("$.detail").value("El viaje no existe."));
    }

    settlementApi.export(driverToken, settlementId).andExpect(status().isForbidden());
    settlementApi.export(opsToken, settlementId).andExpect(status().isOk());
  }
}
