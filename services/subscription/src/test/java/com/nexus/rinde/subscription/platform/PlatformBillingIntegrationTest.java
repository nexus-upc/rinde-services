package com.nexus.rinde.subscription.platform;

import static org.assertj.core.api.Assertions.*;
import static org.mockito.Mockito.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

import com.nexus.rinde.shared.infrastructure.security.JwtClaims;
import com.nexus.rinde.subscription.application.internal.commandservices.SubscriptionLifecycleService;
import com.nexus.rinde.subscription.domain.model.aggregates.*;
import com.nexus.rinde.subscription.infrastructure.persistence.jpa.repositories.*;
import com.nexus.rinde.subscription.platform.infrastructure.PlatformBillingQueries;
import com.nexus.rinde.subscription.platform.infrastructure.PlatformCompanyDirectory;
import com.nexus.rinde.support.AbstractIntegrationTest;
import io.jsonwebtoken.Jwts;
import java.math.BigDecimal;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDateTime;
import java.time.YearMonth;
import java.time.ZoneOffset;
import java.time.temporal.ChronoUnit;
import java.util.*;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.context.bean.override.mockito.MockitoBean;

class PlatformBillingIntegrationTest extends AbstractIntegrationTest {
  private static final String KEY = "separate-platform-billing-integration-secret-12345";
  @Autowired PlanRepository plans;
  @Autowired SubscriptionRepository subscriptions;
  @Autowired PaymentRepository payments;
  @Autowired JdbcTemplate jdbcTemplate;
  @MockitoBean PlatformCompanyDirectory companies;

  @DynamicPropertySource
  static void platformProperties(DynamicPropertyRegistry registry) {
    registry.add("rinde.platform.jwt.secret", () -> KEY);
  }

  private String owner() {
    return Jwts.builder()
        .subject(UUID.randomUUID().toString())
        .issuer("rinde-platform")
        .audience()
        .add("rinde-platform-api")
        .and()
        .claim("scope", "PLATFORM")
        .claim("role", "PLATFORM_OWNER")
        .claim("email", "owner@example.invalid")
        .expiration(Date.from(Instant.now().plusSeconds(300)))
        .signWith(JwtClaims.signingKey(KEY))
        .compact();
  }

  @Test
  void createsAndWithdrawsAnImmutablePlanWithAudit() throws Exception {
    String token = owner();
    String body =
        mockMvc
            .perform(
                post("/api/v1/platform/plans")
                    .header("Authorization", "Bearer " + token)
                    .contentType(MediaType.APPLICATION_JSON)
                    .content(
                        "{\"name\":\"Plan"
                            + " inicial\",\"monthlyPrice\":99.90,\"unitLimit\":10,\"reason\":\"Catálogo"
                            + " inicial\"}"))
            .andExpect(status().isCreated())
            .andReturn()
            .getResponse()
            .getContentAsString();
    UUID id = UUID.fromString(objectMapper.readTree(body).get("planId").asText());
    subscriptions.saveAndFlush(Subscription.pendingPayment(UUID.randomUUID(), id));
    mockMvc
        .perform(
            patch("/api/v1/platform/plans/" + id + "/availability")
                .header("Authorization", "Bearer " + token)
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"active\":false,\"reason\":\"Nueva versión comercial\"}"))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.active").value(false));
    assertThat(plans.findById(id).orElseThrow().getMonthlyPrice()).isEqualByComparingTo("99.90");
    mockMvc
        .perform(get("/api/v1/platform/audit/billing").header("Authorization", "Bearer " + token))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.total").value(2));
  }

  @Test
  void listsRealSubscriptionsAndPaymentsUsingTheCompanyDirectory() throws Exception {
    UUID tenant = UUID.randomUUID();
    Plan plan = plans.saveAndFlush(new Plan("Plan de prueba", new BigDecimal("80.00"), 5, true));
    Subscription subscription =
        subscriptions.saveAndFlush(Subscription.pendingPayment(tenant, plan.getPlanId()));
    Payment payment =
        Payment.pending(
            tenant,
            subscription.getSubscriptionId(),
            "fixture-payment",
            new BigDecimal("80.00"),
            Instant.now());
    payment.confirm("fixture-confirmation");
    payments.saveAndFlush(payment);
    when(companies.names(anyCollection())).thenReturn(Map.of(tenant, "Transportes de prueba"));
    String token = owner();
    mockMvc
        .perform(get("/api/v1/platform/subscriptions").header("Authorization", "Bearer " + token))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.items[0].companyName").value("Transportes de prueba"));
    mockMvc
        .perform(get("/api/v1/platform/payments").header("Authorization", "Bearer " + token))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.items[0].amount").value(80));
    mockMvc
        .perform(
            get("/api/v1/platform/billing/overview").header("Authorization", "Bearer " + token))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.confirmedAmount").value(80))
        .andExpect(jsonPath("$.paymentMode").value("SIMULATED"));
  }

  @Test
  void companyCannotManagePlansAndOwnerCannotUseCompanyApis() throws Exception {
    api.registerAndVerifyTenant("company@example.invalid");
    String company = api.accessTokenFor("company@example.invalid");
    mockMvc
        .perform(get("/api/v1/platform/plans").header("Authorization", "Bearer " + company))
        .andExpect(status().is4xxClientError());
    mockMvc
        .perform(get("/api/v1/plans").header("Authorization", "Bearer " + owner()))
        .andExpect(status().isUnauthorized());
  }

  @Test
  void rejectsUnreasonedOrInvalidPlanChanges() throws Exception {
    mockMvc
        .perform(
            post("/api/v1/platform/plans")
                .header("Authorization", "Bearer " + owner())
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"name\":\"Plan\",\"monthlyPrice\":0,\"unitLimit\":0,\"reason\":\" \"}"))
        .andExpect(status().isBadRequest());
    assertThat(plans.count()).isZero();
  }

  @Test
  void returnsMonthlyCollectionsSeriesAndValidatesRange() throws Exception {
    UUID tenant = UUID.randomUUID();
    Plan plan = plans.saveAndFlush(new Plan("Plan Mensual", new BigDecimal("100.00"), 10, true));
    Subscription subscription =
        subscriptions.saveAndFlush(Subscription.pendingPayment(tenant, plan.getPlanId()));

    YearMonth currentMonth = YearMonth.now(PlatformBillingQueries.BILLING_ZONE);
    YearMonth twoMonthsAgo = currentMonth.minusMonths(2);

    insertPayment(tenant, subscription.getSubscriptionId(), "100.00", "CONFIRMED", twoMonthsAgo.atDay(1).atTime(15, 0));
    insertPayment(tenant, subscription.getSubscriptionId(), "50.00", "CONFIRMED", currentMonth.atDay(1).atTime(15, 0));
    insertPayment(tenant, subscription.getSubscriptionId(), "75.00", "PENDING", currentMonth.atDay(1).atTime(16, 0));
    insertPayment(tenant, subscription.getSubscriptionId(), "40.00", "REJECTED", twoMonthsAgo.atDay(2).atTime(17, 0));

    String token = owner();
    mockMvc
        .perform(get("/api/v1/platform/billing/monthly").header("Authorization", "Bearer " + token))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.length()").value(6))
        .andExpect(jsonPath("$[0].month").value(currentMonth.minusMonths(5).toString()))
        .andExpect(jsonPath("$[3].month").value(twoMonthsAgo.toString()))
        .andExpect(jsonPath("$[3].confirmedPayments").value(1))
        .andExpect(jsonPath("$[3].confirmedAmount").value(100))
        .andExpect(jsonPath("$[4].confirmedPayments").value(0))
        .andExpect(jsonPath("$[4].confirmedAmount").value(0))
        .andExpect(jsonPath("$[5].month").value(currentMonth.toString()))
        .andExpect(jsonPath("$[5].confirmedPayments").value(1))
        .andExpect(jsonPath("$[5].confirmedAmount").value(50));

    mockMvc
        .perform(
            get("/api/v1/platform/billing/monthly")
                .param("months", "0")
                .header("Authorization", "Bearer " + token))
        .andExpect(status().isBadRequest())
        .andExpect(jsonPath("$.detail").value("El número de meses debe estar entre 1 y 12."));

    mockMvc
        .perform(
            get("/api/v1/platform/billing/monthly")
                .param("months", "13")
                .header("Authorization", "Bearer " + token))
        .andExpect(status().isBadRequest())
        .andExpect(jsonPath("$.detail").value("El número de meses debe estar entre 1 y 12."));
  }

  @Test
  void queriesMonthlyAcrossYearAndAttentionWindowWithInjectedClock() {
    Instant fixedNow = Instant.parse("2026-02-15T12:00:00Z");
    Clock fixedClock = Clock.fixed(fixedNow, ZoneOffset.UTC);
    PlatformBillingQueries fixedQueries =
        new PlatformBillingQueries(jdbcTemplate, companies, fixedClock);

    Plan plan = plans.saveAndFlush(new Plan("Plan Flota", new BigDecimal("120.00"), 10, true));
    UUID tenantInGrace = UUID.randomUUID();
    UUID tenantExpiringNow = UUID.randomUUID();
    UUID tenantExpiringEdge = UUID.randomUUID();
    UUID tenantPending = UUID.randomUUID();
    UUID tenantOutsideFuture = UUID.randomUUID();
    UUID tenantOutsidePast = UUID.randomUUID();
    UUID tenantExpiredPastGrace = UUID.randomUUID();
    UUID tenantSuspended = UUID.randomUUID();

    UUID subNov =
        insertSubscriptionRow(
            tenantOutsideFuture,
            plan.getPlanId(),
            "ACTIVE",
            fixedNow.plus(7, ChronoUnit.DAYS).plusSeconds(1));
    insertPayment(
        tenantOutsideFuture, subNov, "150.00", "CONFIRMED", LocalDateTime.of(2025, 11, 20, 14, 0));
    insertPayment(
        tenantOutsideFuture, subNov, "90.00", "PENDING", LocalDateTime.of(2025, 12, 10, 8, 0));

    Instant graceExpiresAt = fixedNow.minus(2, ChronoUnit.DAYS);
    insertSubscriptionRow(tenantInGrace, plan.getPlanId(), "EXPIRED", graceExpiresAt);
    insertSubscriptionRow(tenantExpiringNow, plan.getPlanId(), "ACTIVE", fixedNow);
    insertSubscriptionRow(
        tenantExpiringEdge, plan.getPlanId(), "EXPIRING", fixedNow.plus(7, ChronoUnit.DAYS));
    insertSubscriptionRow(tenantPending, plan.getPlanId(), "PENDING_PAYMENT", null);
    insertSubscriptionRow(
        tenantOutsidePast, plan.getPlanId(), "ACTIVE", fixedNow.minusSeconds(1));
    insertSubscriptionRow(
        tenantExpiredPastGrace,
        plan.getPlanId(),
        "EXPIRED",
        fixedNow.minus(SubscriptionLifecycleService.GRACE_PERIOD));
    insertSubscriptionRow(
        tenantSuspended, plan.getPlanId(), "SUSPENDED", fixedNow.minus(1, ChronoUnit.DAYS));

    when(companies.names(anyCollection()))
        .thenReturn(
            Map.of(
                tenantInGrace, "Empresa En Gracia",
                tenantExpiringNow, "Empresa Hoy",
                tenantExpiringEdge, "Empresa Limite",
                tenantPending, "Empresa Pendiente"));

    var monthly = fixedQueries.monthly(6);
    assertThat(monthly)
        .extracting(PlatformBillingQueries.MonthlyCollectionRow::month)
        .containsExactly("2025-09", "2025-10", "2025-11", "2025-12", "2026-01", "2026-02");
    assertThat(monthly.get(2).confirmedPayments()).isEqualTo(1L);
    assertThat(monthly.get(2).confirmedAmount()).isEqualByComparingTo("150.00");
    assertThat(monthly.get(3).confirmedPayments()).isZero();

    var attention = fixedQueries.attention();
    assertThat(attention).hasSize(4);
    assertThat(attention.get(0).tenantId()).isEqualTo(tenantInGrace);
    assertThat(attention.get(0).reason())
        .isEqualTo(PlatformBillingQueries.AttentionReason.GRACE_PERIOD);
    assertThat(attention.get(0).expiresAt()).isEqualTo(graceExpiresAt);
    assertThat(attention.get(1).tenantId()).isEqualTo(tenantExpiringNow);
    assertThat(attention.get(1).reason())
        .isEqualTo(PlatformBillingQueries.AttentionReason.EXPIRING);
    assertThat(attention.get(1).expiresAt()).isEqualTo(fixedNow);
    assertThat(attention.get(2).tenantId()).isEqualTo(tenantExpiringEdge);
    assertThat(attention.get(2).expiresAt()).isEqualTo(fixedNow.plus(7, ChronoUnit.DAYS));
    assertThat(attention.get(3).tenantId()).isEqualTo(tenantPending);
    assertThat(attention.get(3).reason())
        .isEqualTo(PlatformBillingQueries.AttentionReason.PENDING_PAYMENT);
    assertThat(attention.get(3).expiresAt()).isNull();
  }

  @Test
  void countsLateNovemberLimaPaymentInNovemberAgainstDatabase() {
    UUID tenant = UUID.randomUUID();
    Plan plan = plans.saveAndFlush(new Plan("Plan Lima", new BigDecimal("120.00"), 10, true));
    Subscription subscription =
        subscriptions.saveAndFlush(Subscription.pendingPayment(tenant, plan.getPlanId()));

    // 30 de noviembre 22:00 en America/Lima equivale a 1 de diciembre 03:00 en UTC.
    insertPayment(
        tenant, subscription.getSubscriptionId(), "120.00", "CONFIRMED", LocalDateTime.of(2026, 12, 1, 3, 0));
    // 1 de diciembre 00:00 en America/Lima equivale a 1 de diciembre 05:00 en UTC.
    insertPayment(
        tenant, subscription.getSubscriptionId(), "80.00", "CONFIRMED", LocalDateTime.of(2026, 12, 1, 5, 0));

    PlatformBillingQueries novQueries =
        new PlatformBillingQueries(
            jdbcTemplate,
            companies,
            Clock.fixed(Instant.parse("2026-12-01T03:00:00Z"), ZoneOffset.UTC));
    var novSeries = novQueries.monthly(2);
    assertThat(novSeries)
        .containsExactly(
            new PlatformBillingQueries.MonthlyCollectionRow("2026-10", 0L, BigDecimal.ZERO),
            new PlatformBillingQueries.MonthlyCollectionRow(
                "2026-11", 1L, new BigDecimal("120.00")));

    PlatformBillingQueries decQueries =
        new PlatformBillingQueries(
            jdbcTemplate,
            companies,
            Clock.fixed(Instant.parse("2026-12-15T15:00:00Z"), ZoneOffset.UTC));
    var decSeries = decQueries.monthly(2);
    assertThat(decSeries)
        .containsExactly(
            new PlatformBillingQueries.MonthlyCollectionRow(
                "2026-11", 1L, new BigDecimal("120.00")),
            new PlatformBillingQueries.MonthlyCollectionRow(
                "2026-12", 1L, new BigDecimal("80.00")));
  }

  @Test
  void companyTokenReceivesForbiddenAndAnonymousReceivesUnauthorizedOnNewBillingInsights()
      throws Exception {
    api.registerAndVerifyTenant("insights-company@example.invalid");
    String companyToken = api.accessTokenFor("insights-company@example.invalid");

    mockMvc
        .perform(
            get("/api/v1/platform/billing/monthly")
                .header("Authorization", "Bearer " + companyToken))
        .andExpect(status().isForbidden())
        .andExpect(jsonPath("$.detail").value("No tiene permisos para realizar esta operación."));

    mockMvc
        .perform(
            get("/api/v1/platform/billing/attention")
                .header("Authorization", "Bearer " + companyToken))
        .andExpect(status().isForbidden())
        .andExpect(jsonPath("$.detail").value("No tiene permisos para realizar esta operación."));

    mockMvc.perform(get("/api/v1/platform/billing/monthly")).andExpect(status().isUnauthorized());
    mockMvc.perform(get("/api/v1/platform/billing/attention")).andExpect(status().isUnauthorized());
  }

  @Test
  void openApiDocumentsMonthlyAndAttentionEndpoints() throws Exception {
    String docs =
        mockMvc
            .perform(get("/v3/api-docs"))
            .andExpect(status().isOk())
            .andReturn()
            .getResponse()
            .getContentAsString();
    var paths = objectMapper.readTree(docs).get("paths");
    assertThat(paths.has("/api/v1/platform/billing/monthly")).isTrue();
    assertThat(paths.has("/api/v1/platform/billing/attention")).isTrue();
  }

  private void insertPayment(
      UUID tenantId, UUID subscriptionId, String amount, String status, LocalDateTime createdAt) {
    String eventId = "PENDING".equals(status) ? null : "evt-" + UUID.randomUUID();
    String failureReason = "REJECTED".equals(status) ? "Rechazo de prueba" : null;
    jdbcTemplate.update(
        "insert into subscription.payments"
            + " (payment_id, tenant_id, subscription_id, provider_event_id, provider_reference,"
            + " amount, status, failure_reason, created_at)"
            + " values (?, ?, ?, ?, ?, ?, ?, ?, ?)",
        UUID.randomUUID(),
        tenantId,
        subscriptionId,
        eventId,
        "ref-" + UUID.randomUUID(),
        new BigDecimal(amount),
        status,
        failureReason,
        createdAt);
  }

  private UUID insertSubscriptionRow(UUID tenantId, UUID planId, String status, Instant expiresAt) {
    UUID id = UUID.randomUUID();
    LocalDateTime startsAt =
        expiresAt == null ? null : LocalDateTime.ofInstant(expiresAt.minus(30, ChronoUnit.DAYS), ZoneOffset.UTC);
    LocalDateTime expiresAtUtc =
        expiresAt == null ? null : LocalDateTime.ofInstant(expiresAt, ZoneOffset.UTC);
    jdbcTemplate.update(
        "insert into subscription.subscriptions"
            + " (subscription_id, tenant_id, plan_id, status, starts_at, expires_at)"
            + " values (?, ?, ?, ?, ?, ?)",
        id,
        tenantId,
        planId,
        status,
        startsAt,
        expiresAtUtc);
    return id;
  }
}
