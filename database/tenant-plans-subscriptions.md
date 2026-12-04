# Planes y suscripciones por gimnasio

Usa la [sesión global](global-authentication.md), selecciona un gimnasio con
`POST /api/v1/auth/gym` y envía CSRF en las escrituras. El servidor revalida el ámbito y
los permisos. Los identificadores de planes, perfiles y suscripciones se consultan dentro de
ese gimnasio.

| Ruta bajo `/api/v1` | Permiso y comportamiento |
|---|---|
| `GET /plans`, `GET /plans/{id}` | Propietario y administrador ven el catálogo completo. El socio ve los planes activos. |
| `POST /plans`, `PUT /plans/{id}`, `POST /plans/{id}/deactivate` | Propietario y administrador. Alta, edición y desactivación. Las suscripciones existentes siguen disponibles. |
| `GET /subscriptions`, `GET /subscriptions/{id}` | Propietario y administrador ven el historial del gimnasio, con filtro opcional `clienteId`. El socio solo ve el suyo. |
| `POST /subscriptions` | Propietario y administrador. Registra `clienteId` y `planId`. Exige socio activo, plan disponible y ausencia de una suscripción activa incompatible. |
| `POST /subscriptions/{id}/renew` | Propietario y administrador. Recibe `fechaFinEsperada` en ISO y rechaza reintentos con una fecha que ya cambió. |
| `POST /subscriptions/{id}/change` | Propietario y administrador. Recibe `planId`, cancela el contrato vigente y registra el nuevo en la misma transacción. |
| `POST /subscriptions/{id}/cancel` | Propietario y administrador. Cancela el contrato vigente, conserva su historial y responde con éxito si ya estaba cancelado. |

Las colecciones aceptan `page` desde 0 y `size` entre 1 y 100. El cuerpo de plan incluye
`nombre`, `descripcion`, `precioContrato`, `duracionDias`, `beneficios`, `incluyeClases`
y `destacado`. Los precios se expresan en COP enteros.

## Contratos, vencimiento y acceso a clases

- La vigencia empieza en la fecha local del gimnasio, inclusive. La fecha de fin es exclusiva.
  Un contrato vencido aparece como `VENCIDA` aunque aún no haya otro cambio que escriba ese estado.
- La renovación de un contrato vigente añade la duración y el importe del plan actual, conserva
  el beneficio de clases pactado y aumenta el importe total contratado. Renovar el último
  contrato vencido crea un periodo nuevo. Los planes desactivados quedan fuera de nuevas altas y
  renovaciones.
- Cambiar de plan cierra el anterior y abre el plazo nuevo desde hoy, sin trasladar días ni
  generar reembolsos. Cancelar quita la elegibilidad inmediatamente para nuevas inscripciones.
- El alta a clase requiere membresía activa y una suscripción vigente del mismo gimnasio con el
  beneficio de clases contratado. La inscripción y los cambios de suscripción se ordenan mediante
  bloqueos sobre el perfil del socio. Si la inscripción se confirma primero, queda registrada
  hasta que se cancele explícitamente. Cancelar una inscripción propia sigue disponible después
  de perder la elegibilidad.
- El importe registrado es el **contratado**. La API no registra recibos, estados de pago
  exitoso, ni cobros. Las cuentas por cobrar, pagos y facturación se incorporarán por separado.
  Estos contratos son del socio con su gimnasio. La futura facturación de Fortiva al gimnasio
  tendrá su propio modelo.

## Migración y legado

V7 agrega ámbito a planes y suscripciones, protege con claves foráneas compuestas la relación
entre socio y plan y usa una clave única para reservar un solo contrato activo por cliente del
gimnasio. El flujo histórico conserva IDs, datos y sus reglas anteriores. Su columna
`precio_pagado` se conserva por compatibilidad y contiene el importe histórico del plan, sin
constancia de pago. Para filas con gimnasio debe quedar nula. Las consultas heredadas quedan
limitadas al ámbito histórico.

Aplica V7 junto con la versión que filtra planes y suscripciones por ámbito. Una vez que existan
filas de gimnasio, no arranques una versión anterior sobre esa misma base. Para una reversión,
restaura una copia verificada del momento previo al cambio, como indica la [guía MySQL](README.md).
