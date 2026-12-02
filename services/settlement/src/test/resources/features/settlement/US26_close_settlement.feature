# language: es
Característica: US26 Cerrar la liquidación de un viaje
  Como administrador u operador de la empresa
  Quiero cerrar la liquidación de un viaje
  Para consolidar los gastos aprobados, calcular el balance y bloquear modificaciones

  Antecedentes:
    Dado que existe una empresa verificada con RUC "20123456789" y administrador "ana@andes.pe"
    Y que el administrador "ana@andes.pe" inició sesión
    Y que el administrador invitó a "Luis Quispe" con el correo "luis@andes.pe" y el rol "DRIVER"
    Y que "luis@andes.pe" definió la contraseña "Clave-De-Luis-2026" con su enlace de invitación
    Y que existe el vehículo "camión"
    Y que el administrador programa el viaje "viaje" de "Lima" a "Arequipa" con carga "Repuestos" y salida "HOY+5"
    Y que el administrador asigna el viaje "viaje" al vehículo "camión" y al conductor "luis@andes.pe"
    Y que el conductor "luis@andes.pe" inició sesión
    Y que el conductor inicia el viaje "viaje"
    Y que el conductor "luis@andes.pe" finaliza el viaje "viaje"
    Y que existe la liquidación "liq" del viaje "viaje"

  Escenario: Cerrar liquidación abierta
    Cuando el administrador cierra la liquidación "liq"
    Entonces la respuesta tiene código 200
    Y la respuesta incluye el campo "status" con el valor "CLOSED"

  Escenario: No se puede cerrar una liquidación ya cerrada
    Dado que el administrador cerró la liquidación "liq"
    Cuando el administrador cierra la liquidación "liq"
    Entonces la respuesta tiene código 409

  Escenario: Cerrar liquidación inexistente devuelve 404
    Cuando el administrador cierra una liquidación con id inexistente
    Entonces la respuesta tiene código 404

  Escenario: La liquidación suma solo los gastos aprobados del viaje
    Y que el conductor registró un gasto "propio" de tipo "FUEL" por el monto "50.00" con clave "KEY-PROPIO-2026" en el viaje "viaje"
    Y que el administrador "ana@andes.pe" aprobó el gasto "propio"
    Y que el conductor registró un gasto "pendiente" de tipo "TOLL" por el monto "20.00" con clave "KEY-PENDIENTE-2026" en el viaje "viaje"
    Y que el administrador "ana@andes.pe" observó el gasto "pendiente"
    Cuando el administrador cierra la liquidación "liq"
    Entonces la respuesta tiene código 200
    Y la respuesta incluye el campo "expenseTotalAmount" con el valor "50.0"

  Escenario: No se cierra la liquidación mientras haya gastos sin revisar
    Y que el conductor registró un gasto "sin revisar" de tipo "TOLL" por el monto "20.00" con clave "KEY-SIN-REVISAR-2026" en el viaje "viaje"
    Cuando el administrador cierra la liquidación "liq"
    Entonces la respuesta tiene código 409
    Y el mensaje de error contiene "gastos sin revisar"
    Cuando el administrador consulta la liquidación "liq"
    Entonces la respuesta tiene código 200
    Y la respuesta incluye el campo "status" con el valor "OPEN"

  Escenario: El conductor no puede cerrar liquidaciones
    Cuando el conductor "luis@andes.pe" intenta cerrar la liquidación "liq"
    Entonces la respuesta tiene código 403

  Escenario: Cerrar liquidación requiere autenticación
    Cuando una persona sin token intenta cerrar la liquidación "liq"
    Entonces la respuesta tiene código 401

  Escenario: Un administrador de otra empresa no puede cerrar la liquidación
    Dado que existe una empresa verificada con RUC "20987654321" y administrador "otro@otra.pe"
    Y que el administrador "otro@otra.pe" inició sesión
    Cuando el administrador cierra la liquidación "liq"
    Entonces la respuesta tiene código 404
    Y el mensaje de error es "La liquidación no existe."

  Escenario: Dos cierres al mismo tiempo dejan una sola liquidación cerrada
    Dado que el conductor registró un gasto "combustible" de tipo "FUEL" por el monto "80.00" con clave "KEY-CARRERA-2026" en el viaje "viaje"
    Y que el administrador "ana@andes.pe" aprobó el gasto "combustible"
    Cuando dos administradores cierran la liquidación "liq" al mismo tiempo
    Entonces un cierre responde 200 y el otro 409
    Y se publica un solo evento SettlementClosed
    Cuando el administrador consulta la liquidación "liq"
    Entonces la respuesta incluye el campo "status" con el valor "CLOSED"
    Y la respuesta incluye 1 gastos cerrados en la liquidación

  Escenario: Un gasto aprobado después del cierre no cambia la liquidación cerrada
    Dado que el conductor registró un gasto "propio" de tipo "FUEL" por el monto "50.00" con clave "KEY-ANTES-CIERRE" en el viaje "viaje"
    Y que el administrador "ana@andes.pe" aprobó el gasto "propio"
    Y que el administrador cerró la liquidación "liq"
    Y que el conductor registró un gasto "tardío" de tipo "TOLL" por el monto "30.00" con clave "KEY-DESPUES-CIERRE" en el viaje "viaje"
    Y que el administrador "ana@andes.pe" aprobó el gasto "tardío"
    Cuando el administrador consulta la liquidación "liq"
    Entonces la respuesta tiene código 200
    Y la respuesta incluye el campo "expenseTotalAmount" con el valor "50.0"
    Y la respuesta incluye 1 gastos cerrados en la liquidación
    Cuando el administrador recalcula la liquidación "liq"
    Entonces la respuesta tiene código 409
    Y el mensaje de error es "La liquidación ya fue cerrada."
