package com.nexus.rinde.settlement.interfaces.rest.resources;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.UUID;

/** Gasto aprobado que quedó incluido en la liquidación al cerrarla. */
public record ClosedExpenseResource(
    UUID expenseId, String category, BigDecimal amount, String currency, LocalDate expenseDate) {}
