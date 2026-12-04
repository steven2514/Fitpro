# Clientes y entrenadores por gimnasio

El API usa la sesión global de Fortiva. Inicia sesión con `/api/v1/auth/login` y selecciona
un gimnasio con `POST /api/v1/auth/gym`. Consulta el [contrato de autenticación](global-authentication.md)
para cookies y CSRF. El ámbito sale de esa selección y de una membresía vigente. Envía los datos
del perfil y el correo de la cuenta destinataria al crear un perfil. El servidor busca el correo
dentro de las membresías activas del gimnasio. El correo no fusiona ni reasigna cuentas.

| Operación | Permisos |
|---|---|
| `GET /api/v1/clients`, `GET /api/v1/trainers` | `GYM_OWNER` y `GYM_ADMIN`. Aceptan `q`, `page` desde 0 y `size` de 1 a 100. |
| `GET /api/v1/clients/{id}`, `GET /api/v1/trainers/{id}` | Gestión del gimnasio, o el titular de su propio perfil con `MEMBER` o `TRAINER`, respectivamente. |
| `POST` a la colección | Gestión del gimnasio. Cuerpo `{"email":"socio@example.test","profile":{...}}`. Exige identidad y rol activo compatible en el gimnasio. |
| `PUT` o `DELETE` por ID | Gestión del gimnasio. PUT recibe los campos de perfil directamente. DELETE elimina el perfil si no hay referencias que lo impidan. |

El cliente recibe `nombre`, `apellido`, `documento`, `telefono` y `direccion` como datos editables.
El entrenador recibe `nombre`, `especialidad`, `horario` y `telefono`. El correo proviene de la
identidad global. El borrado de un perfil conserva su identidad y membresía. Los perfiles ajenos
responden como no encontrados para quien puede consultar el módulo.

V5 suma `tenant_id` e identidad a ambas tablas. Una clave foránea compuesta garantiza que el
perfil se relacione con una membresía del mismo gimnasio. Hay un perfil por identidad y gimnasio
en cada tabla. En clientes, los documentos se mantienen únicos dentro del gimnasio y se conserva
la unicidad del documento dentro del legado.

Los paneles heredados solo usan filas con `tenant_id IS NULL`. V5 conserva esas filas, sus
credenciales y relaciones. Las filas de gimnasio usan credenciales globales y no se incorporan
a los formularios, reportes ni relaciones del flujo legado. Para adoptar filas antiguas, conserva
la correspondencia tipo e ID, verifica el vínculo y la membresía, concilia duplicados y migra
las dependencias en el mismo corte. Las clases, rutinas, planes y demás módulos aún requieren
sus propias migraciones y pruebas de aislamiento antes de reasignar registros relacionados.
