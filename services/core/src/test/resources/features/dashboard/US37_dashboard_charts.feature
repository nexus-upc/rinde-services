# language: es
Característica: US37 Ver los gráficos de la operación
  Como administrador u operador de la empresa
  Quiero ver el gasto por categoría, los viajes por estado y el gasto por vehículo
  Para ver en qué se va el dinero del periodo sin armar reportes a mano

  Antecedentes:
    Dado que existe una empresa verificada con RUC "20123456789" y administrador "ana@andes.pe"
    Y que el administrador "ana@andes.pe" inició sesión
    Y que el administrador invitó a "Luis Quispe" con el correo "luis@andes.pe" y el rol "DRIVER"
    Y que "luis@andes.pe" definió la contraseña "Clave-De-Luis-2026" con su enlace de invitación
    Y que el administrador registró el vehículo "camión" con placa "XYZ-001", marca "Volvo", modelo "FH16", año 2023 y capacidad "20000"
    Y que el administrador programa el viaje "viaje" de "Lima" a "Arequipa" con carga "Repuestos" y salida "HOY"
    Y que el administrador asigna el viaje "viaje" al vehículo "camión" y al conductor "luis@andes.pe"

  Escenario: Los gráficos suman solo los gastos aprobados del periodo
    Dado que existe un gasto aprobado de "120.00" soles con fecha "HOY-3" en el viaje "viaje"
    Y que existe un gasto aprobado de "80.00" soles con fecha "HOY-40" en el viaje "viaje"
    Cuando el administrador consulta los gráficos del periodo "HOY-7" a "HOY"
    Entonces la respuesta tiene código 200
    Y el gráfico "expensesByCategory" muestra "FUEL" con "120.00"
    Y el gráfico "expensesByCategory" muestra "TOLL" con "0"
    Y el gráfico "expensesByVehicle" muestra "XYZ-001" con "120.00"
    Y la respuesta incluye el campo "currency" con el valor "PEN"
    Y la respuesta incluye el campo "partial" con el valor "false"

  Escenario: Los viajes se cuentan por estado según su fecha de salida
    Cuando el administrador consulta los gráficos del periodo "HOY-7" a "HOY"
    Entonces la respuesta tiene código 200
    Y el gráfico "tripsByStatus" muestra "ASSIGNED" con "1"
    Y el gráfico "tripsByStatus" muestra "IN_ROUTE" con "0"

  Escenario: Un periodo invertido se rechaza
    Cuando el administrador consulta los gráficos del periodo "HOY" a "HOY-7"
    Entonces la respuesta tiene código 400
    Y el mensaje de error es "La fecha final no puede ser anterior a la inicial."
