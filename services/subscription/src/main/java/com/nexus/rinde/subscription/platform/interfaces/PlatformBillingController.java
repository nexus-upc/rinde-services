package com.nexus.rinde.subscription.platform.interfaces;

import com.nexus.rinde.shared.infrastructure.security.*;
import com.nexus.rinde.shared.interfaces.rest.PageResource;
import com.nexus.rinde.subscription.platform.application.PlatformPlanService;
import com.nexus.rinde.subscription.platform.infrastructure.PlatformBillingQueries;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.Parameter;
import io.swagger.v3.oas.annotations.media.Content;
import io.swagger.v3.oas.annotations.media.Schema;
import io.swagger.v3.oas.annotations.responses.ApiResponse;
import io.swagger.v3.oas.annotations.responses.ApiResponses;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import jakarta.validation.constraints.*;
import java.math.BigDecimal;
import java.util.List;
import java.util.UUID;
import org.springframework.http.HttpStatus;
import org.springframework.http.ProblemDetail;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.validation.annotation.Validated;
import org.springframework.web.bind.annotation.*;

@RestController
@Validated
@RequestMapping("/api/v1/platform")
@PreAuthorize("hasAuthority('ROLE_PLATFORM_OWNER')")
@Tag(
    name = "Platform billing",
    description =
        "Catálogo, suscripciones, pagos, cobros mensuales, atención y auditoría para el dueño de"
            + " Rinde (US43 a US45 y US49)")
public class PlatformBillingController {
  private final PlatformPlanService plans;
  private final PlatformBillingQueries queries;

  public PlatformBillingController(PlatformPlanService plans, PlatformBillingQueries queries) {
    this.plans = plans;
    this.queries = queries;
  }

  @Operation(summary = "Resumen comercial de la plataforma (US44)")
  @GetMapping("/billing/overview")
  public PlatformBillingQueries.Overview overview() {
    return queries.overview();
  }

  @Operation(
      summary = "Cobros confirmados por mes (US49)",
      description =
          "Devuelve una fila por mes desde el más antiguo hasta el mes actual en hora de Lima"
              + " (America/Lima). Los meses sin pagos confirmados aparecen en cero.")
  @ApiResponses({
    @ApiResponse(responseCode = "200", description = "Serie mensual de cobros confirmados"),
    @ApiResponse(
        responseCode = "400",
        description = "El número de meses está fuera del rango permitido (1 a 12)",
        content =
            @Content(
                mediaType = "application/problem+json",
                schema = @Schema(implementation = ProblemDetail.class))),
    @ApiResponse(
        responseCode = "401",
        description = "Falta el token de plataforma o no es válido",
        content =
            @Content(
                mediaType = "application/problem+json",
                schema = @Schema(implementation = ProblemDetail.class))),
    @ApiResponse(
        responseCode = "403",
        description = "El token no pertenece al dueño de la plataforma",
        content =
            @Content(
                mediaType = "application/problem+json",
                schema = @Schema(implementation = ProblemDetail.class)))
  })
  @GetMapping("/billing/monthly")
  public List<PlatformBillingQueries.MonthlyCollectionRow> monthly(
      @Parameter(
              description = "Cantidad de meses a consultar (entre 1 y 12)",
              example = "6",
              schema = @Schema(defaultValue = "6", minimum = "1", maximum = "12"))
          @RequestParam(defaultValue = "6")
          int months) {
    return queries.monthly(months);
  }

  @Operation(
      summary = "Empresas que piden atención comercial (US49)",
      description =
          "Lista las suscripciones vencidas en periodo de gracia, las que vencen en los próximos"
              + " 7 días y las que esperan su primer pago, ordenadas por la fecha de vencimiento"
              + " más próxima.")
  @ApiResponses({
    @ApiResponse(responseCode = "200", description = "Suscripciones que requieren atención"),
    @ApiResponse(
        responseCode = "401",
        description = "Falta el token de plataforma o no es válido",
        content =
            @Content(
                mediaType = "application/problem+json",
                schema = @Schema(implementation = ProblemDetail.class))),
    @ApiResponse(
        responseCode = "403",
        description = "El token no pertenece al dueño de la plataforma",
        content =
            @Content(
                mediaType = "application/problem+json",
                schema = @Schema(implementation = ProblemDetail.class))),
    @ApiResponse(
        responseCode = "503",
        description = "No se pudo consultar el directorio de empresas en IAM",
        content =
            @Content(
                mediaType = "application/problem+json",
                schema = @Schema(implementation = ProblemDetail.class)))
  })
  @GetMapping("/billing/attention")
  public List<PlatformBillingQueries.AttentionRow> attention() {
    return queries.attention();
  }

  @Operation(summary = "Listar los planes del catálogo (US43)")
  @GetMapping("/plans")
  public PageResource<PlatformPlanService.PlanRow> plans(
      @RequestParam(defaultValue = "0") @Min(0) @Max(1000000) int page,
      @RequestParam(defaultValue = "20") @Min(1) @Max(100) int size) {
    return plans.list(page, size);
  }

  @Operation(summary = "Crear un plan con motivo (US43)")
  @PostMapping("/plans")
  @ResponseStatus(HttpStatus.CREATED)
  public PlatformPlanService.PlanRow create(
      @Valid @RequestBody CreatePlan body, @AuthenticationPrincipal PlatformPrincipal principal) {
    return plans.create(
        body.name().trim(), body.monthlyPrice(), body.unitLimit(), body.reason().trim(), principal);
  }

  @Operation(summary = "Retirar o volver a publicar un plan con motivo (US43)")
  @PatchMapping("/plans/{id}/availability")
  public PlatformPlanService.PlanRow availability(
      @PathVariable UUID id,
      @Valid @RequestBody Availability body,
      @AuthenticationPrincipal PlatformPrincipal principal) {
    return plans.availability(id, body.active(), body.reason().trim(), principal);
  }

  @Operation(summary = "Consultar las suscripciones de las empresas (US44)")
  @GetMapping("/subscriptions")
  public PageResource<PlatformBillingQueries.SubscriptionRow> subscriptions(
      @RequestParam(required = false) UUID tenantId,
      @RequestParam(defaultValue = "0") @Min(0) @Max(1000000) int page,
      @RequestParam(defaultValue = "20") @Min(1) @Max(100) int size) {
    return queries.subscriptions(tenantId, page, size);
  }

  @Operation(summary = "Consultar los pagos de prueba de las empresas (US44)")
  @GetMapping("/payments")
  public PageResource<PlatformBillingQueries.PaymentRow> payments(
      @RequestParam(required = false) UUID tenantId,
      @RequestParam(defaultValue = "0") @Min(0) @Max(1000000) int page,
      @RequestParam(defaultValue = "20") @Min(1) @Max(100) int size) {
    return queries.payments(tenantId, page, size);
  }

  @Operation(summary = "Auditoría de cambios del catálogo (US45)")
  @GetMapping("/audit/billing")
  public PageResource<PlatformAuditTrail.Entry> audit(
      @RequestParam(defaultValue = "0") @Min(0) @Max(1000000) int page,
      @RequestParam(defaultValue = "20") @Min(1) @Max(100) int size) {
    return plans.audit(page, size);
  }

  public record CreatePlan(
      @NotBlank @Size(max = 80) String name,
      @NotNull @DecimalMin("0.01") @Digits(integer = 8, fraction = 2) BigDecimal monthlyPrice,
      @NotNull @Min(1) @Max(100000) Integer unitLimit,
      @NotBlank @Size(min = 3, max = 500) String reason) {}

  public record Availability(
      @NotNull Boolean active, @NotBlank @Size(min = 3, max = 500) String reason) {}
}
