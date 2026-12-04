# Clases e inscripciones por gimnasio

Usa [la sesión global](global-authentication.md) y selecciona el gimnasio con `POST /api/v1/auth/gym`.
La API deriva el ámbito de la sesión y revalida identidad, gimnasio y membresía. Los IDs del
cuerpo y de la ruta se consultan dentro de ese ámbito.

| Método y ruta bajo `/api/v1/classes` | Permiso y comportamiento |
|---|---|
| `GET /` | Propietarios y administradores ven las clases del gimnasio. Entrenadores ven sus asignaciones. Socios ven el horario, con filtro opcional `disponibles=true`. Acepta `diaSemana`, `page` desde 0 y `size` de 1 a 100. |
| `GET /{id}` | Mismos permisos que el listado. Incluye participantes en forma de recuento y cupos libres. |
| `POST /`, `PUT /{id}` | `GYM_OWNER` y `GYM_ADMIN`. Gestionan nombre, descripción opcional, capacidad positiva, día semanal, hora local, duración en minutos y entrenador opcional. |
| `DELETE /{id}` | Gestión del gimnasio. Requiere cancelar antes las inscripciones de la clase. |
| `GET /{id}/enrollments` | Gestión del gimnasio o entrenador asignado. Devuelve una página con ID y nombre de cada participante. |
| `POST /{id}/enrollments`, `DELETE /{id}/enrollments/{clienteId}` | Gestión del gimnasio. El alta recibe `{"clienteId":123}` y requiere una suscripción verificable. |
| `GET /{id}/enrollment`, `POST /{id}/enrollment`, `DELETE /{id}/enrollment` | `MEMBER`. Consulta, alta o cancelación de la inscripción propia. El ID del socio sale de su identidad y del gimnasio activo. |

Los horarios se repiten semanalmente y usan la zona del gimnasio. Ejemplo de cuerpo de una clase:

~~~json
{"nombre":"Entrenamiento funcional","capacidad":12,"diaSemana":"MONDAY","hora":"07:30","duracionMinutos":45,"entrenadorId":123}
~~~

El entrenador asignado debe tener un perfil del mismo gimnasio y una membresía activa de entrenador.
Un perfil de socio debe tener membresía activa para inscribirse. Los participantes y horarios
ajenos al ámbito se presentan como no encontrados. Las mutaciones requieren CSRF.

## Elegibilidad y cupos

La regla exige una suscripción activa que incluya clases y pertenezca al mismo gimnasio. Hasta
aislar planes y suscripciones, las altas por la API devuelven `409` porque no pueden
acreditar la elegibilidad. La postura se aplica también a altas solicitadas por administradores.
Los listados y cancelaciones siguen disponibles para relaciones existentes. El flujo histórico
mantiene la comprobación de planes para la autoinscripción y sus permisos operativos previos.

Las altas, reducciones de capacidad y cancelaciones se serializan sobre la fila de la clase.
La transacción verifica duplicados y cupos antes de insertar. La clave primaria de inscripciones
impide duplicados en MySQL. Una prueba de concurrencia sustituye solo el verificador de
suscripciones para ejercitar la escritura cuando haya elegibilidad. Ningún ajuste disponible por
HTTP habilita esa sustitución.

## Migración

V6 agrega ámbito a clases e inscripciones. Sus claves foráneas compuestas comprueban el gimnasio
del entrenador, de la clase y del participante. Una columna generada representa el ámbito
histórico con 0 para que también se validen referencias de filas con `tenant_id` nulo.
Las filas existentes conservan sus IDs y siguen en el ámbito histórico. Los paneles anteriores
solo consultan clases históricas y MySQL impide que sus inscripciones enlacen perfiles de un
gimnasio o viceversa. Revisa y ensaya sobre una copia cualquier reasignación futura que afecte
clases, entrenadores, clientes e inscripciones conjuntamente.
