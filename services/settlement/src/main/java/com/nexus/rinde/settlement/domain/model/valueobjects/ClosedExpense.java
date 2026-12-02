package com.nexus.rinde.settlement.domain.model.valueobjects;

import jakarta.persistence.Column;
import jakarta.persistence.Embeddable;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.UUID;
import org.hibernate.annotations.JdbcTypeCode;
import org.hibernate.type.SqlTypes;

/** Gasto aprobado tal como quedó incluido en la liquidación al cerrarla. */
@Embeddable
public class ClosedExpense {

  @Column(name = "expense_id", nullable = false, updatable = false)
  private UUID expenseId;

  @Column(name = "category", nullable = false, length = 30, updatable = false)
  private String category;

  @Column(name = "amount", nullable = false, precision = 10, scale = 2, updatable = false)
  private BigDecimal amount;

  @JdbcTypeCode(SqlTypes.CHAR)
  @Column(name = "currency", nullable = false, length = 3, updatable = false)
  private String currency;

  @Column(name = "expense_date", updatable = false)
  private LocalDate expenseDate;

  protected ClosedExpense() {}

  public static ClosedExpense from(ApprovedExpense expense, String fallbackCurrency) {
    ClosedExpense closed = new ClosedExpense();
    closed.expenseId = expense.expenseId();
    closed.category = expense.category();
    closed.amount = expense.amount();
    closed.currency = expense.currency() != null ? expense.currency() : fallbackCurrency;
    closed.expenseDate = expense.expenseDate();
    return closed;
  }

  public ApprovedExpense toApprovedExpense() {
    return new ApprovedExpense(expenseId, category, amount, currency, expenseDate, "APPROVED");
  }

  public UUID getExpenseId() {
    return expenseId;
  }

  public String getCategory() {
    return category;
  }

  public BigDecimal getAmount() {
    return amount;
  }

  public String getCurrency() {
    return currency;
  }

  public LocalDate getExpenseDate() {
    return expenseDate;
  }
}
