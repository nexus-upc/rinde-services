package com.nexus.rinde.acceptance;

import static org.assertj.core.api.Assertions.assertThat;

import com.fasterxml.jackson.databind.JsonNode;
import com.nexus.rinde.support.DashboardApi;
import com.nexus.rinde.support.IncidentDouble;
import com.nexus.rinde.support.RelativeDates;
import com.nexus.rinde.support.SettlementDouble;
import io.cucumber.java.es.Cuando;
import io.cucumber.java.es.Dado;
import io.cucumber.java.es.Entonces;
import java.math.BigDecimal;
import java.util.UUID;
import org.springframework.test.web.servlet.MockMvc;

/** Pasos de aceptación BDD para el bounded context Dashboard. */
public class DashboardSteps {

  private final ScenarioContext context;
  private final DashboardApi api;
  private final IncidentDouble incidents;
  private final SettlementDouble settlements;

  public DashboardSteps(
      ScenarioContext context,
      MockMvc mockMvc,
      IncidentDouble incidents,
      SettlementDouble settlements) {
    this.context = context;
    this.api = new DashboardApi(mockMvc);
    this.incidents = incidents;
    this.settlements = settlements;
  }

  @Cuando("el administrador consulta el resumen del viaje {string}")
  public void adminQueriesTripSummary(String tripName) throws Exception {
    String tripId = context.tripIdOf(tripName);
    String token = context.currentAdministratorToken();
    context.record(api.getTripSummary(token, tripId));
  }

  @Cuando("el administrador consulta el resumen de un viaje inexistente")
  public void adminQueriesUnknownTripSummary() throws Exception {
    String token = context.currentAdministratorToken();
    context.record(api.getTripSummary(token, UUID.randomUUID().toString()));
  }

  @Cuando("una persona sin token consulta el resumen del viaje {string}")
  public void unauthenticatedQueriesTripSummary(String tripName) throws Exception {
    String tripId = context.tripIdOf(tripName);
    context.record(api.getTripSummary(null, tripId));
  }

  @Cuando("el administrador consulta el estado de la flota")
  public void adminQueriesFleetStatus() throws Exception {
    String token = context.currentAdministratorToken();
    context.record(api.getFleetStatus(token));
  }

  @Cuando("una persona sin token consulta el estado de la flota")
  public void unauthenticatedQueriesFleetStatus() throws Exception {
    context.record(api.getFleetStatus(null));
  }

  @Cuando("el administrador consulta las métricas operativas")
  public void adminQueriesMetrics() throws Exception {
    String token = context.currentAdministratorToken();
    context.record(api.getMetrics(token));
  }

  @Cuando("el administrador consulta las métricas operativas del periodo {string} a {string}")
  public void adminQueriesMetricsForPeriod(String from, String to) throws Exception {
    String token = context.currentAdministratorToken();
    context.record(
        api.getMetrics(token, RelativeDates.resolve(from), RelativeDates.resolve(to)));
  }

  @Cuando("el administrador consulta los gráficos del periodo {string} a {string}")
  public void adminQueriesChartsForPeriod(String from, String to) throws Exception {
    String token = context.currentAdministratorToken();
    context.record(
        api.getCharts(token, RelativeDates.resolve(from), RelativeDates.resolve(to)));
  }

  /** Busca la serie por categoría, estado o placa y compara su total o su conteo. */
  @Entonces("el gráfico {string} muestra {string} con {string}")
  public void theChartShows(String chart, String label, String expected) throws Exception {
    JsonNode match = null;
    for (JsonNode item : context.body().get(chart)) {
      for (String key : new String[] {"category", "status", "plateNumber"}) {
        if (item.has(key) && label.equals(item.get(key).asText())) match = item;
      }
    }
    assertThat(match).as("serie %s en %s", label, chart).isNotNull();
    JsonNode value = match.has("total") ? match.get("total") : match.get("count");
    assertThat(value.decimalValue()).isEqualByComparingTo(new BigDecimal(expected));
  }

  @Cuando("una persona sin token consulta las métricas operativas")
  public void unauthenticatedQueriesMetrics() throws Exception {
    context.record(api.getMetrics(null));
  }

  @Dado("que la empresa tiene {int} incidencias abiertas")
  public void tenantHasOpenIncidents(int count) {
    incidents.setOpenCount(UUID.fromString(context.currentTenantId()), count);
  }

  @Dado("que el servicio de incidencias no responde")
  public void incidentServiceIsDown() {
    incidents.makeUnavailable();
  }

  @Dado("que hay {int} liquidación pendiente de cierre")
  public void thereAreOpenSettlements(int count) {
    settlements.setOpenCount(UUID.fromString(context.currentTenantId()), count);
  }
}
