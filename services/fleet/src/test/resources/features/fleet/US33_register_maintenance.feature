# language: es
Característica: US33 Registrar mantenimientos de vehículos
  Como administrador o responsable de operaciones
  Quiero registrar los mantenimientos preventivos y correctivos realizados a cada unidad
  Para llevar control técnico y programar las siguientes revisiones

  Antecedentes:
    Dado que existe una empresa verificada con RUC "20123456789" y administrador "ana@andes.pe"
    Y que el administrador "ana@andes.pe" inició sesión
    Y que el administrador registró el vehículo "camion" con placa "ABC-123", marca "Volvo", modelo "FH540", año 2022 y capacidad "15000.00"

  Escenario: Registrar mantenimiento preventivo asociado a un vehículo
    Cuando el administrador registra un mantenimiento "PREVENTIVE" para el vehículo "camion" con ejecución "HOY-5", costo "450.00" y próximo mantenimiento "HOY+60"
    Entonces la respuesta tiene código 201
    Y la respuesta incluye el campo "maintenanceType" con el valor "PREVENTIVE"

  Escenario: Registrar mantenimiento correctivo desde el recurso de mantenimientos
    Cuando el usuario "ana@andes.pe" registra un mantenimiento "CORRECTIVE" para el vehículo "camion" en maintenances con ejecución "HOY-2", costo "920.00" y próximo mantenimiento "HOY+90"
    Entonces la respuesta tiene código 201
    Y la respuesta incluye el campo "maintenanceType" con el valor "CORRECTIVE"

  Escenario: Rechazar mantenimiento cuando la próxima fecha es anterior a la ejecución
    Cuando el administrador registra un mantenimiento "PREVENTIVE" para el vehículo "camion" con ejecución "HOY", costo "300.00" y próximo mantenimiento "HOY-1"
    Entonces la respuesta tiene código 400
    Y el mensaje de error es "La fecha del próximo mantenimiento no puede ser anterior a la fecha de ejecución."

  Escenario: Rechazar mantenimiento con costo negativo
    Cuando el administrador registra un mantenimiento "PREVENTIVE" para el vehículo "camion" con ejecución "HOY-1", costo "-10.00" y próximo mantenimiento "HOY+30"
    Entonces la respuesta tiene código 400
    Y el mensaje de error es "La solicitud tiene datos inválidos."

  Escenario: El responsable de operaciones puede registrar mantenimientos
    Dado que el administrador invitó a "Carlos Mendoza" con el correo "ops@andes.pe" y el rol "OPERATIONS_MANAGER"
    Y que "ops@andes.pe" definió la contraseña "Clave-De-Ops-2026" con su enlace de invitación
    Cuando el usuario "ops@andes.pe" registra un mantenimiento "PREVENTIVE" para el vehículo "camion" con ejecución "HOY-1", costo "350.00" y próximo mantenimiento "HOY+30"
    Entonces la respuesta tiene código 201
    Y la respuesta incluye el campo "maintenanceType" con el valor "PREVENTIVE"

  Escenario: Un conductor no puede registrar mantenimientos
    Dado que el administrador invitó a "Luis Quispe" con el correo "luis@andes.pe" y el rol "DRIVER"
    Y que "luis@andes.pe" definió la contraseña "Clave-De-Luis-2026" con su enlace de invitación
    Cuando el usuario "luis@andes.pe" registra un mantenimiento "PREVENTIVE" para el vehículo "camion" con ejecución "HOY-1", costo "350.00" y próximo mantenimiento "HOY+30"
    Entonces la respuesta tiene código 403

  Escenario: Un usuario de otra empresa no puede registrar mantenimiento a un vehículo ajeno
    Dado que existe una empresa verificada con RUC "20987654321" y administrador "otro@otra.pe"
    Y que el administrador "otro@otra.pe" inició sesión
    Cuando el usuario "otro@otra.pe" registra un mantenimiento "PREVENTIVE" para el vehículo "camion" con ejecución "HOY-1", costo "350.00" y próximo mantenimiento "HOY+30"
    Entonces la respuesta tiene código 404
    Y el mensaje de error es "El vehículo no existe."

  Escenario: Rechazar un mantenimiento cuando la suscripción de la empresa está restringida
    Dado que la suscripción de la empresa con RUC "20123456789" está restringida
    Cuando el administrador registra un mantenimiento "PREVENTIVE" para el vehículo "camion" con ejecución "HOY-5", costo "450.00" y próximo mantenimiento "HOY+60"
    Entonces la respuesta tiene código 403
    Y el mensaje de error contiene "La suscripción está vencida"

  Escenario: Rechazar un mantenimiento desde el recurso de mantenimientos cuando la empresa está restringida
    Dado que la suscripción de la empresa con RUC "20123456789" está restringida
    Cuando el usuario "ana@andes.pe" registra un mantenimiento "CORRECTIVE" para el vehículo "camion" en maintenances con ejecución "HOY-2", costo "920.00" y próximo mantenimiento "HOY+90"
    Entonces la respuesta tiene código 403
    Y el mensaje de error contiene "La suscripción está vencida"
