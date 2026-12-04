# Reportes y avisos por gimnasio

Usa la [sesión global](global-authentication.md) y selecciona el gimnasio con
`POST /api/v1/auth/gym`. El servidor verifica la membresía en todas las consultas y
exportaciones. Solo `GYM_OWNER` y `GYM_ADMIN` pueden usarlas.

| Ruta bajo `/api/v1/reports` | Resultado |
|---|---|
| `GET /dashboard` | Socios y entrenadores con perfil e identidad activos, contratos vigentes, vencimientos próximos, clases, inscritos, capacidad, ocupación e importe contratado en COP. |
| `GET /growth` | Altas de perfiles de socios agrupadas por mes dentro del periodo. |
| `GET /plans` | Contratos vigentes por plan, con el estado actual de cada plan. |
| `GET /classes` | Capacidad, inscritos y ocupación por clase semanal. |
| `GET /export?tipo=DASHBOARD\|GROWTH\|PLANS\|CLASSES` | CSV del mismo reporte autorizado. El nombre de archivo es fijo por tipo y se escapan valores que una hoja de cálculo podría interpretar como fórmulas. |

`dashboard`, `growth` y sus exportaciones aceptan `desde` inclusive y `hasta` exclusivo, en
formato ISO `YYYY-MM-DD`, con un máximo de 366 días. Si se omiten ambos, el periodo comienza
seis meses antes de hoy y abarca el día local actual. Los importes se agrupan por fecha de
inicio del contrato. Una renovación suma su importe al contrato original, así que el total
del periodo describe los contratos iniciados en él, sin atribuir el importe a una fecha
de pago. El sistema todavía carece de registro de pagos recibidos.

Las cifras de vigencia, vencimiento y ocupación corresponden al estado actual. La ocupación
total divide los inscritos entre la capacidad total. Los horarios son semanales y los listados
de clases y planes aceptan `page` desde 0 y `size` de 1 a 100. Sus CSV exportan la página
solicitada. Las consultas agregan en MySQL y excluyen datos físicos, incluso si el
administrador tiene un permiso individual de progreso.

## Avisos automáticos

Activa el job con `FORTIVA_NOTICES_ENABLED=true` y configura el remitente SMTP fuera del
código. El intervalo por defecto es cinco minutos, configurable con
`FORTIVA_NOTICES_INTERVAL` como duración ISO. El trabajo permanece inactivo sin un
remitente SMTP configurado. Examina gimnasios activos por lotes y usa la zona de cada gimnasio.
Los avisos se procesan entre las 08:00 y antes de las 20:00 locales para contratos que
vencen en los próximos cinco días. Solo considera socios activos y vuelve a comprobar las
condiciones al reservar el envío. El flujo histórico conserva sus propios recordatorios.

V10 agrega índices para fechas y la cola `tenant_expiry_notice` con clave única por gimnasio,
suscripción y fecha de fin. Varias réplicas pueden revisar los mismos gimnasios: MySQL
reserva cada fila pendiente con `FOR UPDATE SKIP LOCKED` y confirma la reserva antes de
contactar a SMTP. Un vencimiento que cambió antes de la reserva queda `DISCARDED`.
El correo confirmado por el remitente queda `SENT`.

Si el resultado es incierto, queda `UNCONFIRMED`. Si el proceso se interrumpe después de
reservarlo, puede quedar `SENDING`. Ambos estados requieren conciliación con el proveedor
antes de cualquier reenvío. El trabajo nunca vuelve a reservarlos automáticamente. Esta
decisión evita reintentos duplicados cuando SMTP pudo haber aceptado el mensaje.
