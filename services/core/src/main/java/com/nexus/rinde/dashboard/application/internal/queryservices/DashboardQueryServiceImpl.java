package com.nexus.rinde.dashboard.application.internal.queryservices;

import com.nexus.rinde.dashboard.domain.model.queries.GetDashboardChartsQuery;
import com.nexus.rinde.dashboard.domain.model.queries.GetFleetStatusQuery;
import com.nexus.rinde.dashboard.domain.model.queries.GetOperationalMetricsQuery;
import com.nexus.rinde.dashboard.domain.model.queries.GetTripSummaryQuery;
import com.nexus.rinde.dashboard.domain.services.DashboardQueryService;
import com.nexus.rinde.dashboard.interfaces.rest.resources.DashboardChartsResource;
import com.nexus.rinde.dashboard.interfaces.rest.resources.FleetStatusResource;
import com.nexus.rinde.dashboard.interfaces.rest.resources.FleetStatusResource.DriverSummary;
import com.nexus.rinde.dashboard.interfaces.rest.resources.FleetStatusResource.VehicleSummary;
import com.nexus.rinde.dashboard.interfaces.rest.resources.OpenIncidentItem;
import com.nexus.rinde.dashboard.interfaces.rest.resources.OperationalMetricsResource;
import com.nexus.rinde.dashboard.interfaces.rest.resources.TripSummaryResource;
import com.nexus.rinde.configuration.remote.RemoteServiceUnavailableException;
import com.nexus.rinde.expense.interfaces.acl.ExpenseContextFacade;
import com.nexus.rinde.expense.interfaces.acl.ExpenseSummary;
import com.nexus.rinde.fleet.interfaces.acl.FleetContextFacade;
import com.nexus.rinde.fleet.interfaces.acl.FleetDriverSummary;
import com.nexus.rinde.fleet.interfaces.acl.FleetVehicleSummary;
import com.nexus.rinde.incident.interfaces.acl.IncidentContextFacade;
import com.nexus.rinde.settlement.interfaces.acl.SettlementSummary;
import com.nexus.rinde.settlement.interfaces.acl.SettlementContextFacade;
import com.nexus.rinde.shared.domain.exceptions.BusinessRuleException;
import com.nexus.rinde.shared.domain.exceptions.ResourceNotFoundException;
import com.nexus.rinde.trip.interfaces.acl.TripContextFacade;
import com.nexus.rinde.trip.interfaces.acl.TripSummary;
import java.math.BigDecimal;
import java.time.Clock;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;
import java.util.UUID;
import java.util.stream.Collectors;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;

/** Implementación del servicio de consulta del dashboard operativo. */
@Service
public class DashboardQueryServiceImpl implements DashboardQueryService {

  private static final List<String> EXPENSE_STATUSES =
      List.of("REGISTERED", "PENDING_SUPPORT", "APPROVED", "OBSERVED");

  private final TripContextFacade tripFacade;
  private final SettlementContextFacade settlementFacade;
  private final ExpenseContextFacade expenseFacade;
  private final FleetContextFacade fleetFacade;
  private final IncidentContextFacade incidentFacade;
  private final Clock clock;

  public DashboardQueryServiceImpl(
      TripContextFacade tripFacade,
      SettlementContextFacade settlementFacade,
      ExpenseContextFacade expenseFacade,
      FleetContextFacade fleetFacade,
      IncidentContextFacade incidentFacade,
      Clock clock) {
    this.tripFacade = tripFacade;
    this.settlementFacade = settlementFacade;
    this.expenseFacade = expenseFacade;
    this.fleetFacade = fleetFacade;
    this.incidentFacade = incidentFacade;
    this.clock = clock;
  }

  @Override
  @Transactional(readOnly = true)
  public TripSummaryResource handle(GetTripSummaryQuery query) {
    UUID tenantId = query.tenantId();
    UUID tripId = query.tripId();
    TripSummary trip =
        tripFacade
            .findByIdAndTenantId(tripId, tenantId)
            .orElseThrow(() -> new ResourceNotFoundException("El viaje no existe."));
    List<String> unavailable = new ArrayList<>();

    List<ExpenseSummary> expenses = List.of();
    try {
      expenses = expenseFacade.findByTenantIdAndTripId(tenantId, tripId);
    } catch (RemoteServiceUnavailableException ex) {
      unavailable.add("EXPENSE");
    }
    Map<String, Integer> countsByStatus = new LinkedHashMap<>();
    for (String status : EXPENSE_STATUSES) {
      countsByStatus.put(status, 0);
    }
    expenses.forEach(e -> countsByStatus.merge(e.status(), 1, Integer::sum));
    BigDecimal approvedTotal =
        expenses.stream()
            .filter(e -> "APPROVED".equals(e.status()))
            .map(ExpenseSummary::amount)
            .reduce(BigDecimal.ZERO, BigDecimal::add);
    String expenseCurrency =
        expenses.stream()
            .filter(e -> "APPROVED".equals(e.status()))
            .map(ExpenseSummary::currency)
            .findFirst()
            .orElse("PEN");
    int pendingReview =
        countsByStatus.get("REGISTERED") + countsByStatus.get("PENDING_SUPPORT");

    String vehiclePlate = null;
    String driverName = null;
    try {
      vehiclePlate =
          trip.vehicleId() == null
              ? null
              : fleetFacade.findVehiclesByTenantId(tenantId).stream()
                  .filter(v -> trip.vehicleId().equals(v.id()))
                  .map(FleetVehicleSummary::plateNumber)
                  .findFirst()
                  .orElse(null);
      driverName =
          trip.driverId() == null
              ? null
              : fleetFacade.findDriversByTenantId(tenantId).stream()
                  .filter(d -> trip.driverId().equals(d.id()))
                  .map(FleetDriverSummary::fullName)
                  .findFirst()
                  .orElse(null);
    } catch (RemoteServiceUnavailableException ex) {
      unavailable.add("FLEET");
    }

    SettlementSummary settlement = null;
    String deliveryMethod = null;
    try {
      settlement = settlementFacade.findByTripIdAndTenantId(tripId, tenantId).orElse(null);
      deliveryMethod =
          settlementFacade.findLatestAdvanceDeliveryMethod(tripId, tenantId).orElse(null);
    } catch (RemoteServiceUnavailableException ex) {
      unavailable.add("SETTLEMENT");
    }

    List<OpenIncidentItem> openIncidents = List.of();
    try {
      openIncidents =
          incidentFacade.findOpenByTenantId(tenantId).stream()
              .filter(i -> tripId.equals(i.tripId()))
              .map(i -> new OpenIncidentItem(i.id(), i.type(), i.status(), i.reportedAt()))
              .toList();
    } catch (RemoteServiceUnavailableException ex) {
      unavailable.add("INCIDENT");
    }

    return new TripSummaryResource(
        trip.id(),
        trip.code(),
        trip.status(),
        trip.origin(),
        trip.destination(),
        trip.cargoDescription(),
        trip.cargoWeightKg(),
        trip.departureDate(),
        trip.vehicleId(),
        trip.driverId(),
        trip.startedAt(),
        trip.finishedAt(),
        expenses.size(),
        approvedTotal,
        expenseCurrency,
        settlement != null ? settlement.status() : null,
        settlement != null ? settlement.advanceAmount() : null,
        settlement != null ? settlement.advanceBalance() : null,
        vehiclePlate,
        driverName,
        countsByStatus,
        approvedTotal,
        pendingReview,
        deliveryMethod,
        settlement != null ? settlement.id() : null,
        settlement != null ? settlement.closedAt() : null,
        openIncidents,
        !unavailable.isEmpty(),
        List.copyOf(unavailable));
  }

  @Override
  @Transactional(readOnly = true)
  public FleetStatusResource handle(GetFleetStatusQuery query) {
    UUID tenantId = query.tenantId();

    List<FleetVehicleSummary> vehicles = fleetFacade.findVehiclesByTenantId(tenantId);
    List<FleetDriverSummary> drivers = fleetFacade.findDriversByTenantId(tenantId);

    int available = (int) vehicles.stream().filter(v -> "AVAILABLE".equals(v.status())).count();
    int inTrip = (int) vehicles.stream().filter(v -> "IN_TRIP".equals(v.status())).count();
    int inMaintenance =
        (int) vehicles.stream().filter(v -> "IN_MAINTENANCE".equals(v.status())).count();

    int enabled = (int) drivers.stream().filter(d -> "ENABLED".equals(d.status())).count();
    int disabled = (int) drivers.stream().filter(d -> "DISABLED".equals(d.status())).count();

    List<VehicleSummary> vehicleSummaries =
        vehicles.stream()
            .map(
                v ->
                    new VehicleSummary(
                        v.id().toString(),
                        v.plateNumber(),
                        v.brand(),
                        v.model(),
                        v.status()))
            .toList();

    List<DriverSummary> driverSummaries =
        drivers.stream()
            .map(
                d ->
                    new DriverSummary(
                        d.id().toString(),
                        d.fullName(),
                        d.licenseNumber(),
                        d.licenseCategory(),
                        d.status()))
            .toList();

    return new FleetStatusResource(
        vehicles.size(),
        available,
        inTrip,
        inMaintenance,
        drivers.size(),
        enabled,
        disabled,
        vehicleSummaries,
        driverSummaries);
  }

  @Override
  @Transactional(readOnly = true)
  public OperationalMetricsResource handle(GetOperationalMetricsQuery query) {
    UUID tenantId = query.tenantId();
    LocalDate to = query.to() != null ? query.to() : LocalDate.now(clock);
    LocalDate from = query.from() != null ? query.from() : to.withDayOfMonth(1);
    if (to.isBefore(from)) {
      throw new BusinessRuleException("La fecha final no puede ser anterior a la inicial.");
    }

    List<TripSummary> trips = tripFacade.findByTenantId(tenantId);
    List<ExpenseSummary> expenses = expenseFacade.findByTenantId(tenantId);

    int scheduled = (int) trips.stream().filter(t -> "SCHEDULED".equals(t.status())).count();
    int assigned = (int) trips.stream().filter(t -> "ASSIGNED".equals(t.status())).count();
    int inRoute = (int) trips.stream().filter(t -> "IN_ROUTE".equals(t.status())).count();
    int finished = (int) trips.stream().filter(t -> "FINISHED".equals(t.status())).count();
    int settled = (int) trips.stream().filter(t -> "SETTLED".equals(t.status())).count();

    int approved = (int) expenses.stream().filter(e -> "APPROVED".equals(e.status())).count();
    int pending =
        (int)
            expenses.stream()
                .filter(
                    e ->
                        "PENDING_SUPPORT".equals(e.status())
                            || "REGISTERED".equals(e.status()))
                .count();
    int observed = (int) expenses.stream().filter(e -> "OBSERVED".equals(e.status())).count();

    Map<String, BigDecimal> approvedTotals =
        expenses.stream()
            .filter(e -> "APPROVED".equals(e.status()))
            .filter(e -> e.expenseDate() != null)
            .filter(e -> !e.expenseDate().isBefore(from) && !e.expenseDate().isAfter(to))
            .collect(
                Collectors.groupingBy(
                    e -> e.currency() != null ? e.currency() : "PEN",
                    TreeMap::new,
                    Collectors.reducing(BigDecimal.ZERO, ExpenseSummary::amount, BigDecimal::add)));

    int pendingSettlements = 0;
    boolean settlementUnavailable = false;
    try {
      pendingSettlements = (int) settlementFacade.countOpenByTenantId(tenantId);
    } catch (RemoteServiceUnavailableException ex) {
      settlementUnavailable = true;
    }
    OperationalMetricsResource.Incidents incidents = countOpenIncidents(tenantId);

    return new OperationalMetricsResource(
        new OperationalMetricsResource.Period(from, to),
        trips.size(),
        scheduled,
        assigned,
        inRoute,
        finished,
        settled,
        expenses.size(),
        approved,
        pending,
        observed,
        approvedTotals,
        pendingSettlements,
        incidents,
        settlementUnavailable || "UNAVAILABLE".equals(incidents.source()));
  }

  /**
   * Si Incident no responde, el resto de la consulta sigue disponible: la cifra queda vacía y la
   * fuente, marcada como no disponible (DEC-28).
   */
  private OperationalMetricsResource.Incidents countOpenIncidents(UUID tenantId) {
    try {
      return new OperationalMetricsResource.Incidents(
          incidentFacade.countOpenByTenantId(tenantId), "AVAILABLE");
    } catch (RemoteServiceUnavailableException ex) {
      return new OperationalMetricsResource.Incidents(null, "UNAVAILABLE");
    }
  }

  @Override
  public DashboardChartsResource handle(GetDashboardChartsQuery query) {
    throw new ResponseStatusException(
        HttpStatus.NOT_IMPLEMENTED, "Funcionalidad pendiente de implementar en S4-23.");
  }
}
