# RITUNEX web

## Desarrollo local

Requiere Node.js 24 y npm. Desde este directorio, ejecutar `npm ci` y `npm run dev`. Abrir http://127.0.0.1:5173/app/acceso. Vite reenvía `/api/v1` a Spring Boot en `http://127.0.0.1:8080`. Para otro puerto, definir `RITUNEX_API_TARGET` en `.env.local` y reiniciar Vite. Mantener los servicios en loopback.

Para iniciar sesión, levantar el backend con Java 21, una instancia MySQL 8.4 de desarrollo aislada, Flyway y usuarios ficticios con membresías activas. En HTTP local, configurar la cookie Secure según el perfil de desarrollo. Mantener la configuración de producción y sus cookies fuera de la demo. La consola de reportes requiere el esquema de MySQL administrado por Flyway. H2 generado por Hibernate sirve para las pruebas que lo declaran y puede autenticar en una demo, pero carece de columnas y relaciones que los reportes consultan de forma nativa. En local, apuntar Vite a Spring conectado a una base MySQL desechable con Flyway activo y Hibernate en `validate`.

## Verificación

`npm run typecheck`, `npm test` y `npm run build`. GitHub Actions ejecuta estas comprobaciones en un trabajo separado de Maven y MySQL.

El logotipo de acceso se conserva byte por byte a partir del SVG original «Conexión que impulsa». El favicon reutiliza el trazado exacto de su símbolo dentro de un recorte cuadrado. Los iconos de controles proceden de Lucide y Manrope se sirve con la aplicación.

`src/api/http.ts` adjunta el CSRF a las operaciones de escritura y exige un slug para solicitudes de gimnasio. Las consultas privadas incorporan el slug en sus claves y se descartan al cambiar de gimnasio. Los conflictos de contexto requieren confirmación manual. El backend sigue validando permisos en cada operación.

## Auditoría de integración del PR 12

La demo H2 anterior arrancaba con Flyway desactivado y DDL generado por Hibernate. El dashboard consulta, entre otros, `suscripcion.importe_contratado` de V7 y el alcance por gimnasio de la tabla de inscripciones. Ese esquema parcial causaba el HTTP 500. La prueba de aceptación se ejecutó con MySQL Community 8.4.13 portable en loopback, una base vacía migrada hasta V10 y Hibernate en validación. Localmente se usó Vite en el puerto 5174 y Spring en el 8092 para mantener separada la demo anterior.

El dashboard devolvió HTTP 200 a la misma identidad como propietario y administrador en dos gimnasios ficticios. Un socio creado mediante la API en el primer gimnasio se contabilizó allí y el segundo devolvió cero. Una lectura con el contexto anterior produjo 409. Un POST sin CSRF, los reportes para entrenador y socio, la selección ajena de un socio y la selección por un SUPER_ADMIN sin membresía devolvieron 403. Los indicadores procedían de filas persistidas en MySQL.

## Dashboard de gestión

La primera vista operativa muestra el corte en la zona horaria del gimnasio, socios y entrenadores activos, suscripciones vigentes, vencimientos en cinco días, ocupación e importe contratado en COP. El periodo afecta al importe contratado. La fecha final de la interfaz es inclusiva y se convierte en el límite exclusivo de la API. El resumen se carga únicamente para propietarios y administradores con una membresía activa.

El dashboard añade altas mensuales, suscripciones vigentes por plan y ocupación por clase. Usa los tres endpoints de reportes con el gimnasio confirmado. Altas e importes contratados reciben el periodo seleccionado. Planes y clases se paginan de seis en seis. Los estados de carga, error y página vacía conservan mensajes propios.

La recuperación se abre en `/app/recuperar`. Solicita un código por correo y permite canjearlo con una contraseña nueva. Para ensayarla en loopback, configurar Spring Boot con `spring.mail.host` y `spring.mail.port` de un buzón SMTP local de captura. Usar sólo una identidad ficticia. Los códigos se introducen en el formulario y no forman parte de la URL.

## Gestión de socios

Propietarios y administradores acceden desde **Socios**. La API combina búsqueda por nombre, correo o documento con el filtro de estado de membresía y paginación. El detalle consulta las suscripciones vigentes usando la fecha del gimnasio. Los documentos, teléfonos y direcciones aparecen en la ficha individual y se conservan fuera del listado.

Para registrar un perfil, el correo debe pertenecer a un socio con membresía activa en el gimnasio. El flujo de invitación solicita al servidor el envío de un código de un solo uso. El destinatario puede canjearlo en `/app/invitacion`. Si ya tiene cuenta debe autenticarse con el correo invitado. La eliminación solicita confirmación, conserva la identidad y la membresía y respeta las restricciones de integridad de MySQL.

Las operaciones de escritura llevan CSRF y el gimnasio confirmado. Un conflicto vuelve a consultar la selección del servidor y nunca reenvía la escritura. Al cambiar un perfil se invalidan las consultas de socios e indicadores del gimnasio afectado. Para ensayar la invitación en la demo, usar el mismo SMTP de captura local que para la recuperación.

## Entrenadores

Propietarios y administradores pueden buscar entrenadores, filtrar por membresía, paginar, invitar con rol de entrenador y gestionar perfiles. El entrenador accede a **Mi ficha de entrenador** con una membresía activa y sin acciones de gestión. Los apartados de clases y alumnos son paginados. Un alumno autorizado tiene una inscripción en una clase asignada al entrenador y mantiene activas su identidad y su membresía de socio.

Los listados de ambos módulos usan DTO mínimos. Los datos de contacto se reservan a las fichas permitidas por la API. Ante un 401 el frontend borra su caché privada. Tras un 403 o 409 contrasta el gimnasio y rol vigentes, limpia la caché cuando pierde el contexto y evita repetir escrituras.

## Clases e inscripciones

El calendario muestra horarios semanales recurrentes en la zona del gimnasio. El listado y el calendario comparten búsqueda por clase, descripción o entrenador, filtro por día y disponibilidad, y paginación del servidor. Los gestores asignan entrenadores activos y gestionan inscripciones. Cada entrenador consulta únicamente sus clases y participantes. Los socios ven y modifican su propia inscripción. El servidor confirma el beneficio de clases, vigencia y cupos dentro de la transacción de alta. La vista de elegibilidad es informativa.

Los cambios actualizan los indicadores y las fichas relacionadas del gimnasio seleccionado. Un 409 refresca los cupos y verifica el contexto sin repetir la escritura.

## Planes y suscripciones

Desde el gimnasio activo, los gestores pueden crear y editar planes en COP, desactivarlos y contratar, renovar, cambiar o cancelar suscripciones. El listado filtra en MySQL por socio, plan, estado y vencimiento inclusivo. «Próxima a vencer» cubre los próximos cinco días de la zona horaria del gimnasio. El socio ve el catálogo activo y sus propios contratos. La ficha administrativa del socio incluye su historial paginado.

Los importes son valores contratados. La elegibilidad de clases toma el beneficio contratado del periodo vigente. Cancelar o cambiar un plan afecta a nuevas altas y conserva las inscripciones ya confirmadas. El servidor verifica la fecha de fin esperada al renovar y sigue aplicando las reglas de concurrencia.

## Rutinas y catálogo de ejercicios

Los gestores asignan la rutina al socio al crearla y pueden asignar un entrenador si el socio es un alumno autorizado. Cada entrenador trabaja con sus alumnos activos y con sus propias rutinas. Los socios sólo consultan las que les corresponden. Las fichas de socios y entrenadores muestran rutinas asignadas.

El catálogo tiene ámbito de gimnasio y sólo los gestores lo modifican. Se pueden reutilizar sus descripciones e instrucciones al añadir ejercicios. El servidor copia los campos desde el catálogo del gimnasio activo. Las rutinas conservan esa copia al editar o eliminar la plantilla. V11 agrega grupo muscular, descripción y orden opcionales a los ejercicios existentes. Las filas sin orden conservan su secuencia por identificador.

## Nutrición y progreso

Nutrición trabaja con el plan individual del socio. Las comidas recomendadas incluyen calorías, macronutrientes y texto de recomendaciones y objetivos. Los propietarios y administradores seleccionan una ficha antes de consultar o modificar ese plan. El socio consulta sus propias recomendaciones y registra peso y estatura. El historial y los gráficos se construyen con las mediciones devueltas por la API.

El socio concede y revoca acceso por correo, propósito y plazo. Los entrenadores abren el progreso compartido desde un alumno asignado, y el servidor verifica la relación y el consentimiento en cada lectura. La vista comprueba el acceso cada cinco segundos mientras está activa. La revocación en otra pestaña del mismo navegador también solicita una comprobación inmediata. Los datos físicos quedan fuera de los listados operativos y reportes.

## Reportes y avisos administrativos

La ruta del gimnasio termina en `/reportes` y requiere una membresía activa `GYM_OWNER` o `GYM_ADMIN`. Las consultas y descargas usan la sesión global y `X-Fortiva-Tenant`. No incluyen mediciones, nutrición, destinatarios ni contenido de mensajes.

- Crecimiento e importes contratados se filtran por fecha de alta y fecha de inicio, respectivamente. La interfaz incluye la fecha final y la API recibe `hasta` exclusiva. El corte usa la zona horaria del gimnasio.
- Los estados de suscripción y la ocupación son una foto al día del corte. Los vencimientos próximos son un subconjunto de las suscripciones vigentes. El importe contratado usa el valor persistido, aunque el contrato haya vencido o se haya cancelado. El módulo no registra cobros.
- El CSV ofrece resumen, altas, planes, clases y suscripciones. Los reportes paginados exportan la página visible o la primera página de hasta 100 filas cuando se elige otro reporte en el selector.
- `GET /api/v1/reports/subscriptions` devuelve los estados al corte y una página de importes por plan para el periodo. `GET /api/v1/reports/classes` admite `orden=POPULARITY|OCCUPANCY`.
- `GET /api/v1/reports/notices` admite filtro por `estado` y paginación. `SENT` significa aceptación por el servidor SMTP. La aplicación no reenvía automáticamente entregas inciertas. Para revisar `SENDING` y `UNCONFIRMED`, consulta [el procedimiento de conciliación](../docs/tenant-isolation-audit.md).

## Panel del entrenador

La portada del gimnasio muestra un panel exclusivo de `TRAINER`, con acceso a la ficha propia, clases, alumnos y rutinas. `GET /api/v1/trainers/me/dashboard` resuelve el perfil desde la sesión y el gimnasio confirmado. Devuelve totales y hasta cuatro próximas ocurrencias del horario recurrente, calculadas con la fecha y hora del gimnasio.

- Los alumnos se cuentan una sola vez y requieren membresía e identidad activas. Las inscripciones se cuentan por clase, por lo que una misma persona puede figurar en varias. Las rutinas se cuentan únicamente si están asignadas al entrenador y siguen siendo visibles según las reglas del módulo.
- `/alumnos` usa la lista autorizada y paginada del perfil propio. La gestión de rutinas remite a sus flujos existentes. El progreso se consulta en una vista aparte que exige consentimiento vigente, revalida el acceso y descarta el historial al salir.
- Los informes administrativos, las suscripciones y los planes permanecen restringidos. El cambio de gimnasio descarta las consultas privadas del contexto anterior.

## Panel del socio

La portada del gimnasio y `/mi-perfil` tienen vistas exclusivas para `MEMBER`. `GET /api/v1/clients/me/dashboard` y `GET /api/v1/clients/me` resuelven al socio desde la sesión y el gimnasio confirmado. La portada no devuelve correo, teléfono ni identificadores de identidad. La ficha personal muestra únicamente nombre, contacto y estado de la membresía.

- Los días restantes se calculan desde la fecha local del gimnasio hasta la fecha de fin exclusiva. El aviso de vencimiento usa la ventana de cinco días de suscripciones. El acceso a clases refleja el beneficio contratado y el texto de otros beneficios usa el catálogo del plan, incluso si el gimnasio dejó de ofrecerlo.
- Las próximas clases corresponden a las siguientes ocurrencias de los horarios recurrentes en los que consta una inscripción propia. La portada enlaza al detalle para consultar o cancelar la inscripción.
- Las vistas previas reutilizan las consultas propias de rutinas, nutrición y mediciones. El enlace de una rutina lleva al encabezado de ejercicios. La ficha enlaza al control de consentimiento existente y los datos privados se purgan cuando cambia el gimnasio o se pierde el acceso.

## Administración de plataforma

La ruta `/app/plataforma` usa `/api/v1/platform/**` con sesión global y CSRF. El servidor verifica en cada solicitud el rol `SUPER_ADMIN`, el estado y la versión de credenciales. El rol global no crea membresías operativas. Los endpoints de plataforma consultan datos generales, identidades y metadatos de membresía.

El registro de un gimnasio requiere una identidad activa existente como propietaria. Las vinculaciones conservan el rol ya registrado y se pueden activar o suspender según su estado. Para retirar acceso al último propietario se debe vincular primero a otro. Las cuentas globales privilegiadas se aprovisionan de forma explícita fuera de la interfaz. V12 crea la auditoría transaccional y no asigna roles.

V12 conserva el importe y acceso a clases contratados y registra el texto de beneficios en contratos nuevos. El catálogo sigue mostrando su texto actual. Los contratos previos indican que el texto histórico no está registrado. Una extensión de la misma suscripción mantiene sus beneficios registrados y un nuevo contrato captura los de su propio plan.

## Pagos y asistencia

Pagos registra importes COP recibidos por efectivo, transferencias, tarjeta u otro método. El registro de tarjeta guarda el método y nunca solicita datos de tarjeta. Los comprobantes TXT documentan el registro manual. Los administradores registran y anulan pagos con motivo. Los socios consultan sus propios pagos. Los saldos por contrato descuentan pagos vigentes y la cifra recibida del reporte usa la fecha de recepción. La exportación del resumen usa el periodo seleccionado. Los saldos por cohorte incluyen los contratos iniciados en el periodo y todos sus abonos vigentes, incluso de otras fechas. Las anulaciones corrigen el registro y no ejecutan devoluciones.

Asistencia permite registrar entradas, salidas y anulaciones con motivo. Para entrar se requiere una identidad y membresía activas, además de una suscripción vigente. Las métricas cuentan ingresos válidos desde el día, lunes o primer día del mes local. Los administradores generan un QR dirigido a un socio. Al abrirlo con sesión y gimnasio activos, el socio confirma el ingreso. El QR dura dos minutos y solo permite un canje. El campo manual recibe el mismo código. Cambiar de gimnasio descarta el estado y la caché asociados.

Los endpoints en `/api/v1/payments` y `/api/v1/attendance` verifican el gimnasio del servidor. Los registros y sus anulaciones guardan actor, fecha y motivo cuando aplica. Las escrituras de pagos e ingresos admiten claves de idempotencia. El rol de plataforma por sí solo carece de privilegios en ambas áreas.
