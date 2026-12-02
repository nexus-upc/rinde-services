package com.nexus.rinde.settlement.infrastructure.persistence.jpa;

import org.springframework.http.HttpStatus;
import org.springframework.http.ProblemDetail;
import org.springframework.orm.ObjectOptimisticLockingFailureException;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;

/** Convierte un choque de versiones de la liquidación en 409 con un mensaje para el usuario. */
@RestControllerAdvice
public class SettlementConcurrencyAdvice {

  @ExceptionHandler(ObjectOptimisticLockingFailureException.class)
  public ProblemDetail handle(ObjectOptimisticLockingFailureException ex) {
    return ProblemDetail.forStatusAndDetail(
        HttpStatus.CONFLICT,
        "La liquidación cambió mientras se procesaba la operación. Consulte su estado e intente nuevamente.");
  }
}
