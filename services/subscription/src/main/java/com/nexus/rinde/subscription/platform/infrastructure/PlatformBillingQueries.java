package com.nexus.rinde.subscription.platform.infrastructure;

import com.nexus.rinde.shared.domain.exceptions.BusinessRuleException;
import com.nexus.rinde.shared.interfaces.rest.PageResource;
import com.nexus.rinde.subscription.application.internal.commandservices.SubscriptionLifecycleService;
import java.math.BigDecimal;
import java.sql.*;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDateTime;
import java.time.YearMonth;
import java.time.ZoneId;
import java.time.ZoneOffset;
import java.util.*;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;

/** Proyecciones de lectura sobre el esquema de suscripciones del propio servicio. */
@Repository
public class PlatformBillingQueries {
  private static final int MIN_MONTHS = 1;
  private static final int MAX_MONTHS = 12;
  private static final Duration ATTENTION_WINDOW = Duration.ofDays(7);
  // Los cobros mensuales se cierran por mes calendario de Perú.
  public static final ZoneId BILLING_ZONE = ZoneId.of("America/Lima");

  private final JdbcTemplate jdbc;
  private final PlatformCompanyDirectory companies;
  private final Clock clock;

  public PlatformBillingQueries(
      JdbcTemplate jdbc, PlatformCompanyDirectory companies, Clock clock) {
    this.jdbc = jdbc;
    this.companies = companies;
    this.clock = clock;
  }

  public Overview overview() {
    return new Overview(
        count("select count(*) from subscription.plans"),
        count("select count(*) from subscription.plans where active=true"),
        count("select count(*) from subscription.subscriptions"),
        count("select count(*) from subscription.subscriptions where status='PENDING_PAYMENT'"),
        count("select count(*) from subscription.payments where status='CONFIRMED'"),
        jdbc.queryForObject(
            "select coalesce(sum(amount),0) from subscription.payments where status='CONFIRMED'",
            BigDecimal.class),
        "PEN",
        "SIMULATED");
  }

  public PageResource<SubscriptionRow> subscriptions(UUID tenant, int page, int size) {
    String filter = " where (?::uuid is null or s.tenant_id=?::uuid)";
    long total =
        jdbc.queryForObject(
            "select count(*) from subscription.subscriptions s" + filter,
            Long.class,
            tenant,
            tenant);
    var rows =
        jdbc.query(
            "select s.*,p.name,p.monthly_price from subscription.subscriptions s join"
                + " subscription.plans p on p.plan_id=s.plan_id"
                + filter
                + " order by s.subscription_id limit ? offset ?",
            (rs, i) ->
                new SubscriptionRow(
                    rs.getObject("subscription_id", UUID.class),
                    rs.getObject("tenant_id", UUID.class),
                    null,
                    rs.getObject("plan_id", UUID.class),
                    rs.getString("name"),
                    rs.getString("status"),
                    instant(rs, "starts_at"),
                    instant(rs, "expires_at"),
                    rs.getBigDecimal("monthly_price")),
            tenant,
            tenant,
            size,
            (long) page * size);
    var names = companies.names(rows.stream().map(SubscriptionRow::tenantId).distinct().toList());
    return new PageResource<>(
        rows.stream()
            .map(
                r ->
                    new SubscriptionRow(
                        r.id(),
                        r.tenantId(),
                        names.getOrDefault(r.tenantId(), "Empresa no disponible"),
                        r.planId(),
                        r.planName(),
                        r.status(),
                        r.startsAt(),
                        r.expiresAt(),
                        r.monthlyPrice()))
            .toList(),
        page,
        size,
        total);
  }

  public PageResource<PaymentRow> payments(UUID tenant, int page, int size) {
    String filter = " where (?::uuid is null or p.tenant_id=?::uuid)";
    long total =
        jdbc.queryForObject(
            "select count(*) from subscription.payments p" + filter, Long.class, tenant, tenant);
    var rows =
        jdbc.query(
            "select p.*,pl.name from subscription.payments p join subscription.subscriptions s on"
                + " s.subscription_id=p.subscription_id join subscription.plans pl on"
                + " pl.plan_id=s.plan_id"
                + filter
                + " order by p.created_at desc,p.payment_id desc limit ? offset ?",
            (rs, i) ->
                new PaymentRow(
                    rs.getObject("payment_id", UUID.class),
                    rs.getObject("tenant_id", UUID.class),
                    null,
                    rs.getObject("subscription_id", UUID.class),
                    rs.getString("name"),
                    rs.getBigDecimal("amount"),
                    rs.getString("status"),
                    instant(rs, "created_at"),
                    rs.getString("provider_reference")),
            tenant,
            tenant,
            size,
            (long) page * size);
    var names = companies.names(rows.stream().map(PaymentRow::tenantId).distinct().toList());
    return new PageResource<>(
        rows.stream()
            .map(
                r ->
                    new PaymentRow(
                        r.id(),
                        r.tenantId(),
                        names.getOrDefault(r.tenantId(), "Empresa no disponible"),
                        r.subscriptionId(),
                        r.planName(),
                        r.amount(),
                        r.status(),
                        r.createdAt(),
                        r.reference()))
            .toList(),
        page,
        size,
        total);
  }

  public List<MonthlyCollectionRow> monthly(int months) {
    if (months < MIN_MONTHS || months > MAX_MONTHS) {
      throw new BusinessRuleException("El número de meses debe estar entre 1 y 12.");
    }
    YearMonth currentMonth = YearMonth.from(clock.instant().atZone(BILLING_ZONE));
    YearMonth startMonth = currentMonth.minusMonths(months - 1L);
    LocalDateTime fromInclusiveUtc =
        LocalDateTime.ofInstant(
            startMonth.atDay(1).atStartOfDay(BILLING_ZONE).toInstant(), ZoneOffset.UTC);
    LocalDateTime toExclusiveUtc =
        LocalDateTime.ofInstant(
            currentMonth.plusMonths(1).atDay(1).atStartOfDay(BILLING_ZONE).toInstant(),
            ZoneOffset.UTC);

    var rows =
        jdbc.query(
            "select to_char((created_at at time zone 'UTC') at time zone ?, 'YYYY-MM') as month,"
                + " count(*) as confirmed_payments,"
                + " coalesce(sum(amount), 0) as confirmed_amount"
                + " from subscription.payments"
                + " where status = 'CONFIRMED'"
                + " and created_at >= ?"
                + " and created_at < ?"
                + " group by month",
            (rs, i) ->
                new MonthlyCollectionRow(
                    rs.getString("month"),
                    rs.getLong("confirmed_payments"),
                    rs.getBigDecimal("confirmed_amount")),
            BILLING_ZONE.getId(),
            fromInclusiveUtc,
            toExclusiveUtc);

    Map<String, MonthlyCollectionRow> byMonth = new HashMap<>();
    for (MonthlyCollectionRow row : rows) {
      byMonth.put(row.month(), row);
    }

    List<MonthlyCollectionRow> series = new ArrayList<>(months);
    for (int i = 0; i < months; i++) {
      YearMonth month = startMonth.plusMonths(i);
      String key = month.toString();
      series.add(byMonth.getOrDefault(key, new MonthlyCollectionRow(key, 0L, BigDecimal.ZERO)));
    }
    return List.copyOf(series);
  }

  public List<AttentionRow> attention() {
    Instant now = clock.instant();
    LocalDateTime nowUtc = LocalDateTime.ofInstant(now, ZoneOffset.UTC);
    LocalDateTime graceCutoffUtc =
        LocalDateTime.ofInstant(
            now.minus(SubscriptionLifecycleService.GRACE_PERIOD), ZoneOffset.UTC);
    LocalDateTime cutoffUtc = LocalDateTime.ofInstant(now.plus(ATTENTION_WINDOW), ZoneOffset.UTC);

    var rows =
        jdbc.query(
            "select s.tenant_id,"
                + " p.name as plan_name,"
                + " case"
                + " when s.status = 'PENDING_PAYMENT' then 'PENDING_PAYMENT'"
                + " when s.status = 'EXPIRED' then 'GRACE_PERIOD'"
                + " else 'EXPIRING' end as reason,"
                + " s.expires_at"
                + " from subscription.subscriptions s"
                + " join subscription.plans p on p.plan_id = s.plan_id"
                + " where s.status = 'PENDING_PAYMENT'"
                + " or (s.status = 'EXPIRED'"
                + " and s.expires_at is not null"
                + " and s.expires_at > ?"
                + " and s.expires_at <= ?)"
                + " or (s.status in ('ACTIVE', 'EXPIRING')"
                + " and s.expires_at is not null"
                + " and s.expires_at >= ?"
                + " and s.expires_at <= ?)"
                + " order by s.expires_at asc nulls last, s.subscription_id asc",
            (rs, i) ->
                new AttentionRow(
                    rs.getObject("tenant_id", UUID.class),
                    null,
                    rs.getString("plan_name"),
                    AttentionReason.valueOf(rs.getString("reason")),
                    instant(rs, "expires_at")),
            graceCutoffUtc,
            nowUtc,
            nowUtc,
            cutoffUtc);

    var names = companies.names(rows.stream().map(AttentionRow::tenantId).distinct().toList());
    return rows.stream()
        .map(
            r ->
                new AttentionRow(
                    r.tenantId(),
                    names.getOrDefault(r.tenantId(), "Empresa no disponible"),
                    r.planName(),
                    r.reason(),
                    r.expiresAt()))
        .toList();
  }

  private long count(String sql) {
    return jdbc.queryForObject(sql, Long.class);
  }

  // Hibernate persiste Instant como TIMESTAMP sin zona en UTC; se lee en UTC para evitar desfases.
  private static Instant instant(ResultSet rs, String field) throws SQLException {
    LocalDateTime value = rs.getObject(field, LocalDateTime.class);
    return value == null ? null : value.toInstant(ZoneOffset.UTC);
  }

  public enum AttentionReason {
    GRACE_PERIOD,
    EXPIRING,
    PENDING_PAYMENT
  }

  public record MonthlyCollectionRow(
      String month, long confirmedPayments, BigDecimal confirmedAmount) {}

  public record AttentionRow(
      UUID tenantId,
      String companyName,
      String planName,
      AttentionReason reason,
      Instant expiresAt) {}

  public record Overview(
      long plans,
      long activePlans,
      long subscriptions,
      long pendingSubscriptions,
      long confirmedPayments,
      BigDecimal confirmedAmount,
      String currency,
      String paymentMode) {}

  public record SubscriptionRow(
      UUID id,
      UUID tenantId,
      String companyName,
      UUID planId,
      String planName,
      String status,
      Instant startsAt,
      Instant expiresAt,
      BigDecimal monthlyPrice) {}

  public record PaymentRow(
      UUID id,
      UUID tenantId,
      String companyName,
      UUID subscriptionId,
      String planName,
      BigDecimal amount,
      String status,
      Instant createdAt,
      String reference) {}
}
