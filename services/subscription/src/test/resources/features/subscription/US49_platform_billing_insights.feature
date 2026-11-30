# language: es
Característica: US49 Revisar los cobros por mes y las empresas que piden atención
  Como dueño de la plataforma
  Quiero ver cuánto se cobró en cada mes y qué empresas están por vencer o tienen pagos pendientes
  Para seguir los ingresos y contactar a tiempo a las empresas en riesgo

  Antecedentes:
    Dado que el dueño de Rinde inició sesión en el panel de la plataforma

  Escenario: Cobros por mes incluye meses sin pagos y solo cuenta confirmados
    Dado que la empresa "Transportes Andes" tiene un pago confirmado de "120.00" hace 2 meses
    Y que la empresa "Carga Sur" tiene un pago confirmado de "80.00" en el mes actual
    Y que la empresa "Carga Sur" tiene un pago pendiente de "90.00" hace 1 meses
    Y que la empresa "Ruta Norte" tiene un pago rechazado de "60.00" en el mes actual
    Cuando el dueño consulta los cobros mensuales de los últimos 4 meses
    Entonces la respuesta tiene código 200
    Y la serie mensual tiene 4 meses del más antiguo al actual
    Y el mes de hace 3 meses muestra 0 pagos confirmados por "0"
    Y el mes de hace 2 meses muestra 1 pagos confirmados por "120.00"
    Y el mes de hace 1 meses muestra 0 pagos confirmados por "0"
    Y el mes actual muestra 1 pagos confirmados por "80.00"

  Esquema del escenario: Rechazar una cantidad de meses fuera de rango
    Cuando el dueño consulta los cobros mensuales con months=<meses>
    Entonces la respuesta tiene código 400
    Y el mensaje de error es "El número de meses debe estar entre 1 y 12."

    Ejemplos:
      | meses |
      | 0     |
      | -2    |
      | 13    |

  Escenario: Empresas que piden atención por gracia, vencimiento próximo o primer pago pendiente
    Dado que la empresa "Transportes Andes" tiene una suscripción por vencer del plan "Plan Flota" que vence en 3 días
    Y que la empresa "Ruta Norte" tiene una suscripción activa del plan "Plan Flota" que vence en 5 días
    Y que la empresa "Carga Sur" tiene una suscripción pendiente de pago del plan "Plan Base"
    Y que la empresa "Expreso Lima" tiene una suscripción activa del plan "Plan Flota" que vence en 20 días
    Y que la empresa "Cargo Sur" tiene una suscripción vencida del plan "Plan Base" que venció hace 2 días
    Y que la empresa "Logística Norte" tiene una suscripción vencida del plan "Plan Base" que venció hace 5 días
    Y que la empresa "Fletes Callao" tiene una suscripción suspendida del plan "Plan Base" que venció hace 4 días
    Cuando el dueño consulta las empresas que piden atención
    Entonces la respuesta tiene código 200
    Y la lista de atención contiene exactamente 4 empresas en este orden:
      | empresa           | plan       | motivo          |
      | Cargo Sur         | Plan Base  | GRACE_PERIOD    |
      | Transportes Andes | Plan Flota | EXPIRING        |
      | Ruta Norte        | Plan Flota | EXPIRING        |
      | Carga Sur         | Plan Base  | PENDING_PAYMENT |

  Escenario: Un usuario de empresa recibe 403 al consultar cobros mensuales o empresas que piden atención
    Cuando el administrador de una empresa intenta consultar los cobros mensuales
    Entonces la respuesta tiene código 403
    Y el mensaje de error es "No tiene permisos para realizar esta operación."
    Cuando el administrador de una empresa intenta consultar las empresas que piden atención
    Entonces la respuesta tiene código 403
    Y el mensaje de error es "No tiene permisos para realizar esta operación."
