# Rutinas y ejercicios por gimnasio

Inicia una [sesión global](global-authentication.md) y selecciona un gimnasio mediante
`POST /api/v1/auth/gym`. El servidor vuelve a comprobar la identidad, el gimnasio y la
membresía. El ámbito sale de esa sesión. Las escrituras requieren el encabezado CSRF.

| Ruta bajo `/api/v1/workouts` | Operación |
|---|---|
| `GET /` | Lista paginada de rutinas visibles. Acepta `clienteId`, `page` desde 0 y `size` de 1 a 100. |
| `POST /` | Crea una rutina para `clienteId`. Acepta `entrenadorId` opcional y `rutina` con sus datos. |
| `GET /{id}`, `PUT /{id}`, `DELETE /{id}` | Consulta, edición y eliminación. PUT recibe directamente los campos de la rutina. |
| `GET /{id}/exercises`, `POST /{id}/exercises` | Lista paginada de ejercicios o alta de un ejercicio en la rutina. |
| `GET /{id}/exercises/{ejercicioId}`, `PUT /{id}/exercises/{ejercicioId}`, `DELETE /{id}/exercises/{ejercicioId}` | Detalle, edición y eliminación de un ejercicio. Su ID se valida junto con el de la rutina. |

Las rutinas admiten `nombre`, `objetivo` y `nivel`. Los ejercicios admiten `nombre`,
`series` (1–1000), `repeticiones` (1–10000), `descansoSegundos` (0–86400) e
`instrucciones` (opcional). El cliente y el entrenador se fijan en el alta. Al eliminar una
rutina autorizada también se eliminan sus ejercicios en la misma transacción.

## Permisos

- `GYM_OWNER` y `GYM_ADMIN` gestionan todas las rutinas de su gimnasio. Pueden crear una
  rutina administrativa para un socio activo, o asignarla a su entrenador si existe la relación
  de alumno descrita a continuación.
- `TRAINER` crea, consulta y personaliza rutinas asignadas a su propio perfil para alumnos
  con membresía activa e inscripción en una de sus clases. El servidor deriva su perfil
  desde su identidad y verifica de nuevo la relación al escribir. Cancelar la última inscripción
  compartida o reasignar la clase retira el acceso del entrenador y conserva la rutina del socio.
- `MEMBER` puede consultar sus propias rutinas y ejercicios. Los roles de plataforma siguen
  las mismas reglas de membresía del gimnasio activo.

## Migración

Flyway V8 añade `tenant_id` e índices para rutinas y ejercicios. Las claves foráneas compuestas
exigen que rutina, cliente, entrenador y ejercicio estén en el mismo ámbito. Una clave generada
hace que esta protección también cubra a los registros históricos con `tenant_id` nulo.

Las filas históricas conservan sus IDs, campos y relaciones. El flujo legado puede seguir
consultándolas y modificándolas mediante sus rutas anteriores. La API global opera sobre filas
del gimnasio activo. Una futura reasignación de datos históricos requiere verificar el cliente,
el entrenador y todos los ejercicios antes de trasladar la rutina.
