# language: es
Característica: Avisos de suscripción por correo
  Como administrador de la empresa
  Quiero recibir por correo el aviso de vencimiento y el comprobante de pago de mi suscripción
  Para renovar a tiempo y tener constancia del pago sin recibir correos repetidos

  Antecedentes:
    Dado que existe una empresa verificada con RUC "20123456789" y administrador "ana@andes.pe"
    Y que el administrador "ana@andes.pe" inició sesión

  Escenario: Recibir el aviso de vencimiento de la suscripción
    Cuando llega el aviso de vencimiento de la suscripción con fecha "2026-12-27T05:00:00Z"
    Entonces el administrador "ana@andes.pe" tiene 1 correos de suscripción
    Y el último correo de suscripción tiene el asunto "Tu suscripción vence pronto"

  Escenario: Recibir el comprobante de un pago confirmado sin datos de tarjeta
    Cuando llega el comprobante del pago "PAY-1001" por "149.90"
    Entonces el administrador "ana@andes.pe" tiene 1 correos de suscripción
    Y el último correo de suscripción tiene el asunto "Comprobante de suscripción RINDE"
    Y el último correo de suscripción menciona "PAY-1001"
    Y el último correo de suscripción menciona "RINDE no recibió ni almacenó datos de tarjeta."

  Escenario: Un aviso repetido no envía un segundo correo
    Dado que llegó el comprobante del pago "PAY-1002" por "149.90"
    Cuando llega nuevamente el mismo comprobante
    Entonces el administrador "ana@andes.pe" tiene 1 correos de suscripción
