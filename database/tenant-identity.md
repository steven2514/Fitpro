# Identidad y acceso por gimnasio

V3 agrega `tenant`, `global_identity` y `tenant_membership`. Las tres tablas empiezan vacías
y el cambio conserva las tablas y los datos operativos existentes. El identificador de gimnasio
se usa en persistencia, el slug selecciona el gimnasio y su zona horaria se almacena como un
identificador de Java `ZoneId`. Los timestamps se guardan en UTC.

| Ámbito | Roles |
|---|---|
| Plataforma | `SUPER_ADMIN`, opcional en la identidad global. |
| Gimnasio | `GYM_OWNER`, `GYM_ADMIN`, `TRAINER` y `MEMBER`. Una membresía por par identidad y gimnasio. |

El resolver recibe el slug y toma la identidad del principal autenticado en el servidor. Exige
identidad, gimnasio y membresía activos. Consulta el estado en cada resolución y entrega el ID,
la zona horaria y el rol de esa membresía. Un rol global por sí solo no concede acceso a un
gimnasio. Una identidad puede tener un rol distinto en cada gimnasio.

La primera entrega usa el resolver como servicio interno. El login actual sigue usando cuentas
legadas y sus IDs pueden coincidir entre tablas. Para conectar el resolver a una ruta, un proveedor
de autenticación de confianza deberá emitir el principal global después de comprobar la cuenta
y su enlace. El resolver rechaza principales legados aunque coincida el ID. Los paneles, reportes
y repositorios existentes conservan su comportamiento durante la transición.

## Adopción del legado

1. Ensaya sobre una restauración desechable y guarda recuentos, referencias y origen de los registros.
   Inventaría cada cuenta con el par tabla e ID, que distingue IDs repetidos entre roles.
2. Registra en una tabla de correspondencias de una entrega posterior el gimnasio confirmado,
   la identidad verificada y la evidencia de la decisión. Para cuentas con correos compartidos,
   ausentes o ambiguos, deja el enlace pendiente hasta verificar control de cuenta. Un correo
   coincidente no basta para fusionar perfiles o conceder un permiso.
3. Confirma los roles por gimnasio con un responsable autorizado. Un administrador legado no
   recibe automáticamente `SUPER_ADMIN` ni `GYM_OWNER`. Registra las correspondencias, revisa
   duplicados y conserva las credenciales y referencias legadas hasta validar el corte.
4. Por módulo, agrega primero `tenant_id` nullable, rellénalo solo con correspondencias verificadas
   y concilia recuentos, referencias huérfanas y registros sin asignar. Después incorpora índices,
   `NOT NULL` y claves foráneas compuestas con `tenant_id` para rechazar relaciones cruzadas.
5. Haz que el servicio resuelva el ámbito en servidor y que cada lectura y escritura use ese
   identificador. Activa el flujo solo después de probar acceso cruzado, concurrencia y recuperación
   sobre MySQL de pruebas. Mantén V1, V2 y V3 inmutables tras la integración.

## Siguientes entregas

- Vincular identidades autenticadas al legado con alta, invitación y revocación auditables.
- Migrar clientes y entrenadores, luego clases e inscripciones, rutinas, alimentación y progreso,
  y después planes y suscripciones. En cada entrega comprobar consultas, escrituras y relaciones
  con al menos dos gimnasios.
- Acotar reportes, portada y tareas programadas, incluyendo agregaciones, avisos y cachés.
  Habilitar operación multi-tenant solo cuando todos estos módulos superen pruebas de aislamiento.
- Modelar la facturación futura de Fortiva como una suscripción comercial del gimnasio. Los planes
  que compran sus clientes siguen siendo parte de la operación de ese gimnasio. La membresía
  de acceso conecta identidad y gimnasio y tiene su propio ciclo de vida.
