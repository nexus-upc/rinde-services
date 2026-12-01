package com.nexus.rinde.dashboard.interfaces.rest;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.nexus.rinde.support.AbstractIntegrationTest;
import com.nexus.rinde.support.RelativeDates;
import com.nexus.rinde.incident.interfaces.acl.OpenIncidentSummary;
import com.nexus.rinde.settlement.interfaces.acl.SettlementSummary;
import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.springframework.http.MediaType;

class Sprint4FoundationsIntegrationTest extends AbstractIntegrationTest {

  @Test
  void dashboardChartsAnswerAndNotificationCenterAnswersAndEnforcesRoles() throws Exception {
    UUID tenantId = UUID.randomUUID();
    String adminToken = tokens.issue(UUID.randomUUID(), tenantId, "ADMINISTRATOR", "admin@rinde.pe");
    String driverToken = tokens.issue(UUID.randomUUID(), tenantId, "DRIVER", "driver@rinde.pe");
    UUID notificationId = UUID.randomUUID();

    // C9: Dashboard charts
    mockMvc
        .perform(get("/api/v1/dashboard/charts").header("Authorization", "Bearer " + adminToken))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.currency").value("PEN"))
        .andExpect(jsonPath("$.expensesByCategory.length()").value(6))
        .andExpect(jsonPath("$.tripsByStatus.length()").value(5))
        .andExpect(jsonPath("$.expensesByVehicle").isEmpty())
        .andExpect(jsonPath("$.partial").value(false));
    mockMvc
        .perform(get("/api/v1/dashboard/charts").header("Authorization", "Bearer " + driverToken))
        .andExpect(status().isForbidden());

    // C6: centro de notificaciones implementado en S4-25
    mockMvc
        .perform(get("/api/v1/notifications").header("Authorization", "Bearer " + adminToken))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.items").isArray())
        .andExpect(jsonPath("$.totalItems").value(0));
    mockMvc
        .perform(
            get("/api/v1/notifications")
                .param("type", "INCIDENT_REPORTED,EXPENSE_PENDING_REVIEW")
                .param("unreadOnly", "true")
                .header("Authorization", "Bearer " + adminToken))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.items").isArray());
    mockMvc
        .perform(
            get("/api/v1/notifications")
                .param("type", "INVALID_TYPE")
                .header("Authorization", "Bearer " + adminToken))
        .andExpect(status().isBadRequest())
        .andExpect(
            jsonPath("$.detail").value("El parámetro type contiene un tipo de aviso inválido."));
    mockMvc
        .perform(get("/api/v1/notifications").header("Authorization", "Bearer " + driverToken))
        .andExpect(status().isForbidden());

    mockMvc
        .perform(
            get("/api/v1/notifications/unread-count")
                .header("Authorization", "Bearer " + adminToken))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.count").value(0));
    mockMvc
        .perform(
            get("/api/v1/notifications/unread-count")
                .header("Authorization", "Bearer " + driverToken))
        .andExpect(status().isForbidden());

    mockMvc
        .perform(
            patch("/api/v1/notifications/{id}/read", notificationId)
                .header("Authorization", "Bearer " + adminToken))
        .andExpect(status().isNotFound())
        .andExpect(jsonPath("$.detail").value("La notificación no existe."));
    mockMvc
        .perform(
            patch("/api/v1/notifications/{id}/read", notificationId)
                .header("Authorization", "Bearer " + driverToken))
        .andExpect(status().isForbidden());

    mockMvc
        .perform(
            post("/api/v1/notifications/read-all").header("Authorization", "Bearer " + adminToken))
        .andExpect(status().isNoContent());
    mockMvc
        .perform(
            post("/api/v1/notifications/read-all")
                .header("Authorization", "Bearer " + driverToken))
        .andExpect(status().isForbidden());
  }

  @Test
  void tripSummaryRemains200WithCompatibleSprint4Fields() throws Exception {
    UUID tenantId = UUID.randomUUID();
    UUID tripId = UUID.randomUUID();
    contextDoubles.registerTenant(tenantId, "ops@rinde.pe");
    contextDoubles.scheduleTrip(
        tenantId, tripId, "Lima", "Trujillo", "Carga seca", LocalDate.parse(RelativeDates.resolve("HOY+2")));
    String opsToken =
        tokens.issue(UUID.randomUUID(), tenantId, "OPERATIONS_MANAGER", "ops@rinde.pe");

    mockMvc
        .perform(
            get("/api/v1/dashboard/trips/{tripId}/summary", tripId)
                .header("Authorization", "Bearer " + opsToken))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.tripId").value(tripId.toString()))
        .andExpect(jsonPath("$.expenseCountsByStatus.REGISTERED").value(0))
        .andExpect(jsonPath("$.approvedTotal").value(0))
        .andExpect(jsonPath("$.pendingReviewCount").value(0))
        .andExpect(jsonPath("$.openIncidents").isArray())
        .andExpect(jsonPath("$.partial").value(false))
        .andExpect(jsonPath("$.unavailableSources").isArray());
  }

  @Test
  void tripSummaryCombinesFleetExpensesSettlementAndIncidents() throws Exception {
    UUID tenantId = UUID.randomUUID();
    UUID tripId = UUID.randomUUID();
    UUID otherTripId = UUID.randomUUID();
    UUID vehicleId = UUID.randomUUID();
    UUID driverId = UUID.randomUUID();
    UUID settlementId = UUID.randomUUID();
    UUID incidentId = UUID.randomUUID();
    LocalDate today = LocalDate.parse(RelativeDates.resolve("HOY"));
    contextDoubles.registerTenant(tenantId, "ops@rinde.pe");
    contextDoubles.addVehicle(tenantId, vehicleId, "ABC-123", "Volvo", "FH");
    contextDoubles.addDriver(tenantId, driverId, "Luis Quispe Mamani", "Q12345678", "A-IIIb");
    contextDoubles.scheduleTrip(tenantId, tripId, "Lima", "Trujillo", "Carga seca", today);
    contextDoubles.assignTrip(tripId, vehicleId, driverId);
    expenseDouble.addExpense(
        tenantId, tripId, UUID.randomUUID(), "FUEL", new BigDecimal("180.50"), today, "APPROVED");
    expenseDouble.addExpense(
        tenantId, tripId, UUID.randomUUID(), "TOLL", new BigDecimal("28.40"), today, "OBSERVED");
    expenseDouble.addExpense(
        tenantId, tripId, UUID.randomUUID(), "FOOD", new BigDecimal("35.00"), today, "REGISTERED");
    settlementDouble.setSettlement(
        tripId,
        new SettlementSummary(
            settlementId, "OPEN", new BigDecimal("500.00"), new BigDecimal("319.50"), null),
        "CASH");
    incidentDouble.addOpenIncident(
        tenantId,
        new OpenIncidentSummary(
            incidentId, tripId, vehicleId, "DELAY", "Tráfico", "OPEN", Instant.now()));
    incidentDouble.addOpenIncident(
        tenantId,
        new OpenIncidentSummary(
            UUID.randomUUID(), otherTripId, vehicleId, "BREAKDOWN", "Frenos", "OPEN",
            Instant.now()));
    String opsToken =
        tokens.issue(UUID.randomUUID(), tenantId, "OPERATIONS_MANAGER", "ops@rinde.pe");

    mockMvc
        .perform(
            get("/api/v1/dashboard/trips/{tripId}/summary", tripId)
                .header("Authorization", "Bearer " + opsToken))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.vehiclePlate").value("ABC-123"))
        .andExpect(jsonPath("$.driverName").value("Luis Quispe Mamani"))
        .andExpect(jsonPath("$.expenseCount").value(3))
        .andExpect(jsonPath("$.expenseCountsByStatus.APPROVED").value(1))
        .andExpect(jsonPath("$.expenseCountsByStatus.OBSERVED").value(1))
        .andExpect(jsonPath("$.expenseCountsByStatus.REGISTERED").value(1))
        .andExpect(jsonPath("$.expenseCountsByStatus.PENDING_SUPPORT").value(0))
        .andExpect(jsonPath("$.approvedTotal").value(180.50))
        .andExpect(jsonPath("$.pendingReviewCount").value(1))
        .andExpect(jsonPath("$.settlementId").value(settlementId.toString()))
        .andExpect(jsonPath("$.advanceAmount").value(500.00))
        .andExpect(jsonPath("$.advanceDeliveryMethod").value("CASH"))
        .andExpect(jsonPath("$.openIncidents.length()").value(1))
        .andExpect(jsonPath("$.openIncidents[0].id").value(incidentId.toString()))
        .andExpect(jsonPath("$.partial").value(false));

    incidentDouble.makeUnavailable();
    mockMvc
        .perform(
            get("/api/v1/dashboard/trips/{tripId}/summary", tripId)
                .header("Authorization", "Bearer " + opsToken))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.driverName").value("Luis Quispe Mamani"))
        .andExpect(jsonPath("$.openIncidents.length()").value(0))
        .andExpect(jsonPath("$.partial").value(true))
        .andExpect(jsonPath("$.unavailableSources[0]").value("INCIDENT"));
  }

  @Test
  void dashboardChartsAddApprovedPenExpensesByCategoryVehicleAndTripStatus() throws Exception {
    UUID tenantId = UUID.randomUUID();
    UUID truckA = UUID.randomUUID();
    UUID truckB = UUID.randomUUID();
    UUID driverId = UUID.randomUUID();
    UUID tripA = UUID.randomUUID();
    UUID tripB = UUID.randomUUID();
    UUID tripOld = UUID.randomUUID();
    LocalDate today = LocalDate.parse(RelativeDates.resolve("HOY"));
    LocalDate from = today.minusDays(10);
    contextDoubles.registerTenant(tenantId, "ops@rinde.pe");
    contextDoubles.addVehicle(tenantId, truckA, "ABC-123", "Volvo", "FH");
    contextDoubles.addVehicle(tenantId, truckB, "XYZ-987", "Scania", "R450");
    contextDoubles.addDriver(tenantId, driverId, "Luis Quispe", "Q12345678", "A-IIIb");
    contextDoubles.scheduleTrip(tenantId, tripA, "Lima", "Trujillo", "Carga", today);
    contextDoubles.assignTrip(tripA, truckA, driverId);
    contextDoubles.scheduleTrip(tenantId, tripB, "Lima", "Ica", "Carga", today.minusDays(2));
    contextDoubles.assignTrip(tripB, truckB, driverId);
    contextDoubles.scheduleTrip(tenantId, tripOld, "Lima", "Piura", "Carga", today.minusDays(60));
    expenseDouble.addExpense(
        tenantId, tripA, UUID.randomUUID(), "FUEL", new BigDecimal("300.00"), today, "APPROVED");
    expenseDouble.addExpense(
        tenantId, tripA, UUID.randomUUID(), "TOLL", new BigDecimal("40.00"), today, "APPROVED");
    expenseDouble.addExpense(
        tenantId, tripB, UUID.randomUUID(), "FUEL", new BigDecimal("120.00"), today, "APPROVED");
    expenseDouble.addExpense(
        tenantId, tripB, UUID.randomUUID(), "FOOD", new BigDecimal("50.00"), today, "REGISTERED");
    expenseDouble.addExpense(
        tenantId,
        tripA,
        UUID.randomUUID(),
        "FUEL",
        new BigDecimal("999.00"),
        today.minusDays(40),
        "APPROVED");
    String opsToken =
        tokens.issue(UUID.randomUUID(), tenantId, "OPERATIONS_MANAGER", "ops@rinde.pe");

    mockMvc
        .perform(
            get("/api/v1/dashboard/charts")
                .param("from", from.toString())
                .param("to", today.toString())
                .header("Authorization", "Bearer " + opsToken))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.from").value(from.toString()))
        .andExpect(jsonPath("$.excludedCurrencies").isEmpty())
        .andExpect(jsonPath("$.expensesByCategory[0].category").value("FUEL"))
        .andExpect(jsonPath("$.expensesByCategory[0].total").value(420.00))
        .andExpect(jsonPath("$.expensesByCategory[1].total").value(40.00))
        .andExpect(jsonPath("$.expensesByCategory[2].total").value(0))
        .andExpect(jsonPath("$.tripsByStatus[1].status").value("ASSIGNED"))
        .andExpect(jsonPath("$.tripsByStatus[1].count").value(2))
        .andExpect(jsonPath("$.tripsByStatus[0].count").value(0))
        .andExpect(jsonPath("$.expensesByVehicle.length()").value(2))
        .andExpect(jsonPath("$.expensesByVehicle[0].plateNumber").value("ABC-123"))
        .andExpect(jsonPath("$.expensesByVehicle[0].total").value(340.00))
        .andExpect(jsonPath("$.expensesByVehicle[1].plateNumber").value("XYZ-987"));

    mockMvc
        .perform(
            get("/api/v1/dashboard/charts")
                .param("from", today.toString())
                .param("to", from.toString())
                .header("Authorization", "Bearer " + opsToken))
        .andExpect(status().isBadRequest())
        .andExpect(
            jsonPath("$.detail").value("La fecha final no puede ser anterior a la inicial."));
  }
}
