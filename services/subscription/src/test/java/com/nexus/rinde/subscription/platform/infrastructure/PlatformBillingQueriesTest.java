package com.nexus.rinde.subscription.platform.infrastructure;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.nexus.rinde.shared.domain.exceptions.BusinessRuleException;
import com.nexus.rinde.subscription.application.internal.commandservices.SubscriptionLifecycleService;
import com.nexus.rinde.subscription.platform.infrastructure.PlatformBillingQueries.AttentionReason;
import com.nexus.rinde.subscription.platform.infrastructure.PlatformBillingQueries.AttentionRow;
import com.nexus.rinde.subscription.platform.infrastructure.PlatformBillingQueries.MonthlyCollectionRow;
import java.math.BigDecimal;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.time.temporal.ChronoUnit;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.RowMapper;

class PlatformBillingQueriesTest {

  private static final Clock FIXED_CLOCK =
      Clock.fixed(Instant.parse("2026-02-15T12:00:00Z"), ZoneOffset.UTC);

  private final JdbcTemplate jdbc = mock(JdbcTemplate.class);
  private final PlatformCompanyDirectory companies = mock(PlatformCompanyDirectory.class);
  private final PlatformBillingQueries queries =
      new PlatformBillingQueries(jdbc, companies, FIXED_CLOCK);

  @Test
  void rejectsMonthsOutOfAllowedRange() {
    for (int invalid : List.of(-5, 0, 13)) {
      assertThatThrownBy(() -> queries.monthly(invalid))
          .isInstanceOf(BusinessRuleException.class)
          .hasMessage("El número de meses debe estar entre 1 y 12.");
    }
  }

  @Test
  @SuppressWarnings("unchecked")
  void fillsMissingMonthsInOrderAcrossYearBoundary() {
    when(jdbc.query(
            anyString(),
            any(RowMapper.class),
            anyString(),
            any(LocalDateTime.class),
            any(LocalDateTime.class)))
        .thenReturn(
            List.of(
                new MonthlyCollectionRow("2025-11", 2L, new BigDecimal("240.00")),
                new MonthlyCollectionRow("2026-02", 1L, new BigDecimal("80.00"))));

    List<MonthlyCollectionRow> result = queries.monthly(6);

    assertThat(result)
        .containsExactly(
            new MonthlyCollectionRow("2025-09", 0L, BigDecimal.ZERO),
            new MonthlyCollectionRow("2025-10", 0L, BigDecimal.ZERO),
            new MonthlyCollectionRow("2025-11", 2L, new BigDecimal("240.00")),
            new MonthlyCollectionRow("2025-12", 0L, BigDecimal.ZERO),
            new MonthlyCollectionRow("2026-01", 0L, BigDecimal.ZERO),
            new MonthlyCollectionRow("2026-02", 1L, new BigDecimal("80.00")));
    verify(jdbc)
        .query(
            anyString(),
            any(RowMapper.class),
            org.mockito.ArgumentMatchers.eq("America/Lima"),
            org.mockito.ArgumentMatchers.eq(LocalDateTime.of(2025, 9, 1, 5, 0)),
            org.mockito.ArgumentMatchers.eq(LocalDateTime.of(2026, 3, 1, 5, 0)));
  }

  @Test
  @SuppressWarnings("unchecked")
  void countsNovemberLateLimaPaymentInNovemberWhenUtcIsDecember() {
    Clock fixedLimaNov30Night =
        Clock.fixed(Instant.parse("2026-12-01T03:00:00Z"), ZoneOffset.UTC);
    PlatformBillingQueries fixedQueries =
        new PlatformBillingQueries(jdbc, companies, fixedLimaNov30Night);

    when(jdbc.query(
            anyString(),
            any(RowMapper.class),
            anyString(),
            any(LocalDateTime.class),
            any(LocalDateTime.class)))
        .thenReturn(List.of(new MonthlyCollectionRow("2026-11", 1L, new BigDecimal("120.00"))));

    List<MonthlyCollectionRow> result = fixedQueries.monthly(1);

    assertThat(result)
        .containsExactly(new MonthlyCollectionRow("2026-11", 1L, new BigDecimal("120.00")));

    ArgumentCaptor<String> sqlCaptor = ArgumentCaptor.forClass(String.class);
    ArgumentCaptor<LocalDateTime> fromCaptor = ArgumentCaptor.forClass(LocalDateTime.class);
    ArgumentCaptor<LocalDateTime> toCaptor = ArgumentCaptor.forClass(LocalDateTime.class);
    verify(jdbc)
        .query(
            sqlCaptor.capture(),
            any(RowMapper.class),
            org.mockito.ArgumentMatchers.eq("America/Lima"),
            fromCaptor.capture(),
            toCaptor.capture());

    assertThat(sqlCaptor.getValue())
        .contains("at time zone 'UTC'")
        .contains("at time zone ?");
    LocalDateTime nov30At22LimaInUtc = LocalDateTime.of(2026, 12, 1, 3, 0);
    assertThat(fromCaptor.getValue()).isEqualTo(LocalDateTime.of(2026, 11, 1, 5, 0));
    assertThat(toCaptor.getValue()).isEqualTo(LocalDateTime.of(2026, 12, 1, 5, 0));
    assertThat(nov30At22LimaInUtc)
        .isAfterOrEqualTo(fromCaptor.getValue())
        .isBefore(toCaptor.getValue());
  }

  @Test
  @SuppressWarnings("unchecked")
  void acceptsMinimumAndMaximumMonthBounds() {
    when(jdbc.query(
            anyString(),
            any(RowMapper.class),
            anyString(),
            any(LocalDateTime.class),
            any(LocalDateTime.class)))
        .thenReturn(List.of());

    List<MonthlyCollectionRow> oneMonth = queries.monthly(1);
    List<MonthlyCollectionRow> twelveMonths = queries.monthly(12);

    assertThat(oneMonth).hasSize(1);
    assertThat(oneMonth.get(0).month()).isEqualTo("2026-02");
    assertThat(twelveMonths).hasSize(12);
    assertThat(twelveMonths.get(0).month()).isEqualTo("2025-03");
    assertThat(twelveMonths.get(11).month()).isEqualTo("2026-02");
  }

  @Test
  @SuppressWarnings("unchecked")
  void attentionUsesFallbackCompanyNameWhenDirectoryDoesNotReturnTenant() {
    UUID tenantInGrace = UUID.randomUUID();
    UUID tenantWithKnownName = UUID.randomUUID();
    UUID tenantWithoutName = UUID.randomUUID();
    Instant graceExpiresAt = Instant.parse("2026-02-13T12:00:00Z");
    Instant expiresAt = Instant.parse("2026-02-18T12:00:00Z");

    when(jdbc.query(
            anyString(),
            any(RowMapper.class),
            any(LocalDateTime.class),
            any(LocalDateTime.class),
            any(LocalDateTime.class),
            any(LocalDateTime.class)))
        .thenReturn(
            List.of(
                new AttentionRow(
                    tenantInGrace, null, "Plan Flota", AttentionReason.GRACE_PERIOD, graceExpiresAt),
                new AttentionRow(
                    tenantWithKnownName, null, "Plan Flota", AttentionReason.EXPIRING, expiresAt),
                new AttentionRow(
                    tenantWithoutName,
                    null,
                    "Plan Base",
                    AttentionReason.PENDING_PAYMENT,
                    null)));
    when(companies.names(List.of(tenantInGrace, tenantWithKnownName, tenantWithoutName)))
        .thenReturn(
            Map.of(
                tenantInGrace, "Cargo Sur",
                tenantWithKnownName, "Transportes Andes"));

    List<AttentionRow> result = queries.attention();

    assertThat(result)
        .containsExactly(
            new AttentionRow(
                tenantInGrace,
                "Cargo Sur",
                "Plan Flota",
                AttentionReason.GRACE_PERIOD,
                graceExpiresAt),
            new AttentionRow(
                tenantWithKnownName,
                "Transportes Andes",
                "Plan Flota",
                AttentionReason.EXPIRING,
                expiresAt),
            new AttentionRow(
                tenantWithoutName,
                "Empresa no disponible",
                "Plan Base",
                AttentionReason.PENDING_PAYMENT,
                null));
    verify(jdbc)
        .query(
            anyString(),
            any(RowMapper.class),
            org.mockito.ArgumentMatchers.eq(
                LocalDateTime.ofInstant(
                    FIXED_CLOCK.instant().minus(SubscriptionLifecycleService.GRACE_PERIOD),
                    ZoneOffset.UTC)),
            org.mockito.ArgumentMatchers.eq(
                LocalDateTime.ofInstant(FIXED_CLOCK.instant(), ZoneOffset.UTC)),
            org.mockito.ArgumentMatchers.eq(
                LocalDateTime.ofInstant(FIXED_CLOCK.instant(), ZoneOffset.UTC)),
            org.mockito.ArgumentMatchers.eq(
                LocalDateTime.ofInstant(
                    FIXED_CLOCK.instant().plus(7, ChronoUnit.DAYS), ZoneOffset.UTC)));
  }

  @Test
  @SuppressWarnings("unchecked")
  void attentionReturnsEmptyListWhenNoSubscriptionsMatch() {
    when(jdbc.query(
            anyString(),
            any(RowMapper.class),
            any(LocalDateTime.class),
            any(LocalDateTime.class),
            any(LocalDateTime.class),
            any(LocalDateTime.class)))
        .thenReturn(List.of());
    when(companies.names(List.of())).thenReturn(Map.of());

    assertThat(queries.attention()).isEmpty();
  }
}
