# language: es
Característica: US25 Consultar el detalle de una liquidación
  Como administrador u operador de la empresa
  Quiero consultar el detalle de una liquidación por su identificador
  Para revisar el anticipo entregado y los gastos registrados en el viaje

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

  Escenario: Consultar liquidación existente
    Cuando el administrador consulta la liquidación "liq"
    Entonces la respuesta tiene código 200
    Y la respuesta incluye el campo "status" con el valor "OPEN"
    Y la respuesta incluye el campo "tripId" con el id del viaje "viaje"

  Escenario: Liquidación no encontrada devuelve 404
    Cuando el administrador consulta una liquidación con id inexistente
    Entonces la respuesta tiene código 404

  Escenario: El conductor puede consultar la liquidación de su viaje
    Cuando el conductor "luis@andes.pe" consulta la liquidación "liq"
    Entonces la respuesta tiene código 200

  Escenario: El conductor no puede consultar la liquidación de otro conductor
    Dado que el administrador invitó a "Pedro López" con el correo "pedro@andes.pe" y el rol "DRIVER"
    Y que "pedro@andes.pe" definió la contraseña "Clave-De-Pedro-2026" con su enlace de invitación
    Y que el conductor "pedro@andes.pe" inició sesión
    Cuando el conductor "pedro@andes.pe" consulta la liquidación "liq"
    Entonces la respuesta tiene código 404

  Escenario: Consultar liquidación requiere autenticación
    Cuando una persona sin token consulta la liquidación "liq"
    Entonces la respuesta tiene código 401

  Escenario: Un administrador de otra empresa no puede consultar la liquidación
    Dado que existe una empresa verificada con RUC "20987654321" y administrador "otro@otra.pe"
    Y que el administrador "otro@otra.pe" inició sesión
    Cuando el administrador consulta la liquidación "liq"
    Entonces la respuesta tiene código 404
    Y el mensaje de error es "La liquidación no existe."

  Escenario: Otro conductor recibe 404 al consultar una liquidación ajena
    Dado que el administrador invitó a "Marta Ruiz" con el correo "marta@andes.pe" y el rol "DRIVER"
    Y que "marta@andes.pe" definió la contraseña "Clave-De-Marta-2026" con su enlace de invitación
    Y que el conductor "marta@andes.pe" inició sesión
    Cuando el conductor "marta@andes.pe" consulta la liquidación "liq"
    Entonces la respuesta tiene código 404
    Y el mensaje de error es "La liquidación no existe."

  Escenario: El responsable de operaciones puede consultar la liquidación
    Dado que el administrador invitó a "Óscar Pérez" con el correo "ops@andes.pe" y el rol "OPERATIONS_MANAGER"
    Y que "ops@andes.pe" definió la contraseña "Clave-De-Ops-2026" con su enlace de invitación
    Cuando el usuario "ops@andes.pe" consulta la liquidación "liq"
    Entonces la respuesta tiene código 200
    Y la respuesta incluye el campo "status" con el valor "OPEN"
    Y la respuesta incluye el campo "tripId" con el id del viaje "viaje"
