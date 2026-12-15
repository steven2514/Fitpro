# Portal MEMBER y rutinas personales

## Auditoría previa

- La rama local estaba limpia. `main`, `origin/main` y el PR #27 integrado apuntaban a `a1b26b3`. GitHub no devolvió PR abiertos. Las ramas históricas de los módulos se conservaron. `feat/ritunex-google-auth` quedó solo local en `09c53f6`, con callback global y cuatro pruebas propias fuera de esta entrega. El acceso con Google de la aplicación heredada es independiente. El flujo global con credenciales reales sigue pendiente de verificación.
- La última CI integrada cubría 45 pruebas Java, 59 de integración MySQL, 58 de frontend, un recorrido Playwright y cinco pruebas del control de imágenes. Flyway tenía 14 migraciones. La demo local estaba apagada y el motor Docker local no respondió, por lo que se usa el recorrido de CI con datos ficticios para volver a verificar los cinco roles.
- El módulo existente entrega rutinas asignadas mediante `TenantWorkouts` y `WorkoutStore`. MEMBER ya podía consultar su asignación, con vínculo de perfil operativo; los entrenadores solo ven a sus alumnos autorizados. El catálogo administrativo y el módulo de progreso físico tienen controles propios. El progreso del socio se mantiene bajo los permisos y el consentimiento vigentes.
- Se reutilizan la consulta del catálogo del gimnasio, las tarjetas y formularios RITUNEX, el transporte React Query con CSRF y el selector de gimnasio. El modelo asignado anterior solo contempla un número fijo de series y repeticiones por ejercicio. Mezclar las rutinas privadas con sus consultas administrativas introduciría riesgo de exposición y cambios de comportamiento.

## Implementación

V15 crea `personal_workout`. La clave foránea compuesta exige una membresía entre la identidad propietaria y el gimnasio. La aplicación verifica el rol MEMBER en cada operación, reconstruye el propietario a partir de la sesión y utiliza el bloqueo de membresía existente antes de escribir. Consultas y mutaciones combinan gimnasio, identidad e ID cuando se indica. Un informe administrativo, la ficha de un cliente y la API de rutinas asignadas no consultan esta tabla.

El plan semanal es un agregado JSON tipado en la aplicación y validado como arreglo de siete días en MySQL. Los ejercicios y las series conservan el orden del arreglo. El selector del catálogo toma una copia del nombre del ejercicio. Los cambios del catálogo no se propagan a una rutina anterior. Se admite también un nombre libre. La revisión aumenta al guardar y permite detectar una edición obsoleta. Las duplicaciones crean IDs y revisiones independientes. El límite es de 100 rutinas por identidad y gimnasio, 30 ejercicios por día y 20 series por ejercicio.

Una sesión de entrenamiento futura deberá persistir una copia inmutable del plan ejecutado, con el identificador opcional de rutina, la revisión origen y el contenido ejecutado. Debe sobrevivir a la edición y eliminación de la rutina. La revisión actual es un control de concurrencia y no un historial de sesiones. El formato del plan puede evolucionar antes de incorporar analítica. Los catálogos son específicos de cada gimnasio.

| Endpoint | Operación |
| --- | --- |
| GET /api/v1/personal-workouts | Listar resúmenes propios |
| POST /api/v1/personal-workouts | Crear plan semanal |
| GET /api/v1/personal-workouts/{id} | Consultar plan propio |
| PUT /api/v1/personal-workouts/{id} | Editar con revisión vigente |
| POST /api/v1/personal-workouts/{id}/duplicate | Copiar el último plan guardado |
| DELETE /api/v1/personal-workouts/{id} | Eliminar plan propio |
| GET /api/v1/personal-workouts/catalog | Buscar y paginar el catálogo del gimnasio |

La plantilla Torso-Pierna abre un borrador editable. Requiere guardar para quedar asociada al socio. Los campos de carga, RIR y RPE son opcionales y la plantilla los deja vacíos. El orden se puede cambiar con botones accesibles por teclado. Las rutinas personales no aparecen en el módulo de entrenadores ni en reportes administrativos.

El entrenamiento activo, temporizador, fotografías y estadísticas avanzadas quedan fuera de esta entrega. No hay despliegues ni datos reales.

## Revisión del PR #28

La imagen Temurin instala la corrección de glibc de Ubuntu para CVE-2026-136270. La imagen MySQL actualiza los RPM firmados de OpenSSL y zstd desde Oracle Linux. Los Dockerfiles comprueban las versiones instaladas y la política de publicación sigue evaluando las imágenes reconstruidas con el informe completo de Trivy. [Ubuntu](https://ubuntu.com/security/CVE-2026-136270) · [Oracle Linux OpenSSL](https://linux.oracle.com/errata/ELSA-2026-111466.html) · [Oracle Linux zstd](https://linux.oracle.com/errata/ELSA-2026-109348.html)

Cada ejercicio guardado recibe un UUID del servidor, incluidas las entradas manuales. Los ejercicios elegidos del catálogo conservan también su ID canónico dentro del gimnasio. Una edición o reordenamiento conserva ambos identificadores y una duplicación conserva el linaje de los ejercicios con un ID de rutina nuevo. Un ejercicio manual agregado independientemente tiene su propio UUID aunque se llame igual. Los planes V15 anteriores sin UUID obtienen IDs deterministas derivados de la rutina y su posición previa hasta que una escritura los persiste. El formato sigue dentro del JSON de V15.

Cada ejercicio admite series por repeticiones o por duración en segundos, con campos mutuamente excluyentes. Plancha abdominal usa duración en el borrador Torso-Pierna. Las dos sesiones de la prueba de concurrencia usan la misma revisión y solo una edición puede quedar guardada.
