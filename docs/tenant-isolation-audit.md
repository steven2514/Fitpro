# Auditoría del aislamiento por gimnasio

## Contrato para React

Todas las rutas de la tabla empiezan por `/api/v1`. La cookie de sesión y el token CSRF se envían con las peticiones del navegador. Obtener el nombre de cabecera y el valor del token en GET `/auth/csrf`. Obtener otro token después del inicio y cierre de sesión. Seleccionar el gimnasio con POST `/auth/gym` y conservar el slug devuelto en cada vista. Enviar `X-Fortiva-Tenant` con ese slug en cada petición que dependa de la selección. Un 409 requiere releer GET `/auth/gym`, confirmar el contexto y descartar borradores que correspondan a otro gimnasio. Evitar reenviar automáticamente una escritura después de un conflicto. La cabecera es opcional para clientes existentes y funciona como una precondición. La selección y el permiso se resuelven en el servidor.

En la tabla, **gestión** significa dueño o administrador del gimnasio activo. **Entrenador** y **socio** requieren la membresía local correspondiente. **SUPER_ADMIN** por sí solo carece de acceso a módulos del gimnasio. Una membresía activa independiente aplica su rol local. Un recurso ajeno se busca dentro del alcance autorizado. La API puede devolver 404 o 403 según la operación y si la denegación es de recurso o de rol. Un 401 indica que se requiere autenticación global. Conservar cookies y cabeceras CSRF en un mismo origen o mediante un proxy de frontend de confianza. Cualquier futura habilitación de CORS deberá limitar los orígenes explícitamente.

| Método y ruta relativa | Acceso |
| --- | --- |
| GET /auth/csrf | Público |
| POST /auth/login, /auth/password/forgot, /auth/password/reset, /auth/invitations/accept | Flujos públicos protegidos por CSRF. Aceptar una invitación para una identidad existente requiere esa identidad autenticada |
| GET /auth/gyms, /auth/gym y POST /auth/gym, /auth/logout, /auth/legacy-links | Identidad global. El selector verifica membresía activa. Vincular una cuenta histórica requiere acreditar control de dicha cuenta |
| POST /auth/invitations | Gestión. Puede invitar como TRAINER o MEMBER |
| GET /clients, /trainers | Gestión |
| GET /clients/{id}, /trainers/{id} | Gestión y titular del perfil del rol correspondiente |
| POST /clients, /trainers y PUT, DELETE /clients/{id}, /trainers/{id} | Gestión. Identidad y membresía local verificadas |
| GET /classes, /classes/{id} | Gestión y socio del gimnasio. Entrenador limitado a sus clases |
| POST /classes y PUT, DELETE /classes/{id} | Gestión |
| GET /classes/{id}/enrollments | Gestión y entrenador asignado |
| POST /classes/{id}/enrollments y DELETE /classes/{id}/enrollments/{clientId} | Gestión. Alta sujeta a elegibilidad |
| GET, POST, DELETE /classes/{id}/enrollment | Socio y su propia inscripción. Alta sujeta a elegibilidad y cupo |
| GET /plans, /plans/{id} | Gestión y socio. El socio ve los planes disponibles |
| POST /plans, PUT /plans/{id}, POST /plans/{id}/deactivate | Gestión |
| GET /subscriptions, /subscriptions/{id} | Gestión y socio titular |
| POST /subscriptions, /subscriptions/{id}/renew, /subscriptions/{id}/change, /subscriptions/{id}/cancel | Gestión |
| GET /workouts, /workouts/{id}, /workouts/{workout}/exercises, /workouts/{workout}/exercises/{id} | Gestión, socio titular y entrenador habilitado según autoría y relación operativa |
| POST /workouts, /workouts/{workout}/exercises y PUT, DELETE /workouts/{id}, /workouts/{workout}/exercises/{id} | Gestión y entrenador habilitado según autoría y relación operativa |
| GET /nutrition, /nutrition/{id} | Gestión y socio titular |
| POST /nutrition y PUT, DELETE /nutrition/{id} | Gestión |
| GET /progress/measurements y PUT /progress/measurements/{date} | Socio titular |
| GET, POST /progress/access y DELETE /progress/access/{id} | Socio titular, gestor de sus consentimientos |
| GET /progress/clients/{clientId} | Personal identificado con consentimiento vigente para su finalidad, membresía activa y relación operativa cuando corresponde |
| GET /reports/dashboard, /reports/growth, /reports/plans, /reports/classes, /reports/export | Gestión. Agregaciones del gimnasio sin medidas físicas privadas |

## Hallazgos y controles revisados

- Las cadenas de Spring Security usan contextos y CSRF independientes para la API global y las páginas heredadas. Las rutas públicas heredadas incluyen inicio, login, alta, recuperación y OAuth legado cuando está configurado. Los prefijos de panel aplican los roles históricos. Las entidades operativas que comparten tablas filtran los registros con tenant nulo al consultar por ORM heredado. Las claves relacionales compuestas y el ámbito normalizado de legado evitan mezclar padres e hijos. Los datos históricos se conservan en su ámbito.
- Los perfiles, clases e inscripciones, planes y suscripciones, rutinas y ejercicios, alimentación, progreso y reportes usan la membresía del gimnasio seleccionado. Los almacenes operativos parametrizan valores SQL y vinculan búsqueda por identificador al gimnasio; las claves compuestas refuerzan las escrituras y la integridad. Los reportes y exportaciones excluyen medidas físicas, y el CSV escapa celdas susceptibles de interpretarse como fórmulas.
- En progreso, ser administrador o entrenador por sí solo no habilita la lectura de medidas. Se comprueban titularidad, consentimiento individual, finalidad, vigencia y relación operativa cuando corresponde. Se preservan el historial y la unicidad por fecha. El IMC forma parte del mismo ámbito privado.
- Las vistas heredadas utilizan salida escapada de Thymeleaf para mensajes. La API presenta errores de validación genéricos. El manejador heredado ahora conserva campos y mensajes de validación en la vista y omite valores rechazados en logs y en el modelo de error. Las respuestas incorporan `Referrer-Policy: no-referrer`, la API agrega una CSP restrictiva y la sesión usa cookies con `SameSite=Lax` y seguimiento exclusivo por cookie. Producción conserva la cookie HttpOnly y Secure por defecto.
- Se introdujo la comprobación del slug esperado para detectar el cambio de gimnasio desde otra pestaña antes de resolver los permisos. Las pruebas ejercitan una escritura válida con contexto anterior, CSRF y cambios de rol, suspensión de membresía y versión de credencial en una sesión abierta.
- La identidad global se revalida por estado y versión de credencial. La membresía y el gimnasio se consultan nuevamente en las operaciones tenant. Las escrituras sensibles utilizan transacciones y bloqueos donde se realizan las comprobaciones. El reset consume el token atómicamente y cambia la versión de credencial. Las invitaciones son de un solo uso, verifican su destino y el acceso de su emisor, y restringen los roles de alta.
- Las tareas heredadas operan sobre datos históricos. El proceso tenant visita gimnasios activos, verifica la fecha y ventana local, reclama trabajo con bloqueos de fila e identifica cada vencimiento por gimnasio, suscripción y fecha. Operar ambos procesos requiere mantener la distinción entre los dos conjuntos de datos.

## Conciliación de avisos de vencimiento

1. Investigar por el identificador interno del gimnasio y del aviso en `tenant_expiry_notice`. Registrar la suscripción, el vencimiento y los tiempos UTC de reclamo y finalización. Restringir el acceso a la dirección de correo y a los registros de entrega.
2. Un aviso en `SENDING` puede seguir en proceso o haberse quedado pendiente de confirmación tras una caída. Comprobar la salud del trabajador y el timeout del transporte. Coordinar una pausa de los trabajadores si es necesario. `UNCONFIRMED` indica que la aceptación SMTP no pudo confirmarse.
3. Contrastar los eventos del transporte con el destinatario autorizado y la ventana temporal. Si existe confirmación inequívoca de aceptación, un operador autorizado puede cambiar el estado a `SENT` y completar `finished_at` en una transacción con condiciones de gimnasio, identificador y estado observado. Confirmar una sola fila actualizada y guardar evidencia en el registro operativo.
4. Ante evidencia ambigua, conservar el estado y escalar el caso. Ante evidencia de que nunca se aceptó, cualquier reenvío manual requiere aprobación y trazabilidad. Conservar la fila y la clave de idempotencia. El worker no reintenta estos estados automáticamente. La aceptación SMTP y la entrega final al buzón son eventos distintos.

## Riesgos pendientes

- La revocación se comprueba al procesar operaciones. Una lectura iniciada antes de una suspensión puede terminar. La retirada de una credencial externa tampoco invalida por sí sola una sesión local. Verificar revocación concurrente y sesiones compartidas antes de desplegar varias réplicas.
- El callback global de Google y una estrategia distribuida de limitación de intentos siguen pendientes. El OAuth histórico pertenece a la cadena heredada. Mantener separados los dos flujos y revisar las políticas de vinculación antes de activar el callback global.
- Revisar redacción de rutas de recuperación heredadas a nivel de proxy y accesos. Una política de referrer reduce la propagación de la URL y el token de la ruta puede permanecer en el historial o en registros de infraestructura. Mantener TLS y restringir los proxies que proporcionen cabeceras de forwarding.
- La conciliación de SMTP requiere acceso controlado a evidencia del proveedor. Una caída después del envío puede dejar una entrega indeterminada. Las pruebas usan un transporte simulado y MySQL desechable, con datos ficticios.
- Para habilitar un frontend en un origen independiente, verificar el flujo de cookies, CSRF, TLS y CORS en navegador real. Esta iteración valida los filtros con MockMvc.

