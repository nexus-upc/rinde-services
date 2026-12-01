package com.nexus.rinde.settlement.infrastructure.remote;

import com.nexus.rinde.configuration.remote.RemoteServiceUnavailableException;
import com.nexus.rinde.settlement.interfaces.acl.SettlementContextFacade;
import com.nexus.rinde.settlement.interfaces.acl.SettlementSummary;
import java.math.BigDecimal;
import java.time.Instant;
import java.util.Optional;
import java.util.UUID;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.context.annotation.Primary;
import org.springframework.stereotype.Service;
import org.springframework.web.client.HttpClientErrorException;
import org.springframework.web.client.RestClient;
import org.springframework.web.client.RestClientException;

/** Consulta las liquidaciones en el servicio Settlement separado (puerto 8086). */
@Service
@Primary
@ConditionalOnProperty(name = "rinde.settlement.remote-enabled", havingValue = "true")
public class HttpSettlementContextFacade implements SettlementContextFacade {

  private static final String SERVICE = "liquidaciones";

  private final RestClient client;

  public HttpSettlementContextFacade(@Qualifier("settlementRestClient") RestClient client) {
    this.client = client;
  }

  @Override
  public Optional<SettlementSummary> findByTripIdAndTenantId(UUID tripId, UUID tenantId) {
    try {
      return Optional.ofNullable(
              client
                  .get()
                  .uri(
                      "/api/internal/v1/settlements/tenants/{tenantId}/trips/{tripId}",
                      tenantId,
                      tripId)
                  .retrieve()
                  .body(SettlementResponse.class))
          .map(SettlementResponse::toSummary);
    } catch (HttpClientErrorException.NotFound ex) {
      return Optional.empty();
    } catch (RestClientException ex) {
      throw new RemoteServiceUnavailableException(SERVICE, ex);
    }
  }

  @Override
  public long countOpenByTenantId(UUID tenantId) {
    try {
      OpenCountResponse body =
          client
              .get()
              .uri("/api/internal/v1/settlements/tenants/{tenantId}/open/count", tenantId)
              .retrieve()
              .body(OpenCountResponse.class);
      if (body == null || body.count() == null) {
        throw new RemoteServiceUnavailableException(SERVICE, null);
      }
      return body.count();
    } catch (RestClientException ex) {
      throw new RemoteServiceUnavailableException(SERVICE, ex);
    }
  }

  @Override
  public Optional<String> findLatestAdvanceDeliveryMethod(UUID tripId, UUID tenantId) {
    try {
      return Optional.ofNullable(
              client
                  .get()
                  .uri(
                      "/api/internal/v1/settlements/tenants/{tenantId}/trips/{tripId}/latest-advance-delivery-method",
                      tenantId,
                      tripId)
                  .retrieve()
                  .body(AdvanceDeliveryMethodResponse.class))
          .map(AdvanceDeliveryMethodResponse::deliveryMethod);
    } catch (HttpClientErrorException.NotFound ex) {
      return Optional.empty();
    } catch (RestClientException ex) {
      throw new RemoteServiceUnavailableException(SERVICE, ex);
    }
  }

  record SettlementResponse(
      UUID id, String status, BigDecimal advanceAmount, BigDecimal advanceBalance, Instant closedAt) {
    SettlementSummary toSummary() {
      return new SettlementSummary(id, status, advanceAmount, advanceBalance, closedAt);
    }
  }

  record AdvanceDeliveryMethodResponse(String deliveryMethod) {}

  record OpenCountResponse(Long count) {}
}
