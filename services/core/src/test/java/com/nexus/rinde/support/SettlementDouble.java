package com.nexus.rinde.support;

import com.nexus.rinde.settlement.interfaces.acl.SettlementContextFacade;
import com.nexus.rinde.settlement.interfaces.acl.SettlementSummary;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import org.springframework.stereotype.Component;

/**
 * Doble en memoria de Settlement: las liquidaciones abiertas de cada empresa. Equivale al campo
 * count de GET .../open/count.
 */
@Component
public class SettlementDouble implements SettlementContextFacade {

  private final Map<UUID, Long> openCounts = new ConcurrentHashMap<>();

  public void reset() {
    openCounts.clear();
  }

  public void setOpenCount(UUID tenantId, long count) {
    openCounts.put(tenantId, count);
  }

  @Override
  public Optional<SettlementSummary> findByTripIdAndTenantId(UUID tripId, UUID tenantId) {
    return Optional.empty();
  }

  @Override
  public Optional<String> findLatestAdvanceDeliveryMethod(UUID tripId, UUID tenantId) {
    return Optional.empty();
  }

  @Override
  public long countOpenByTenantId(UUID tenantId) {
    return openCounts.getOrDefault(tenantId, 0L);
  }
}
