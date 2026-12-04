# Alimentación y progreso físico por gimnasio

Usa la [sesión global](global-authentication.md) y selecciona un gimnasio con
`POST /api/v1/auth/gym`. Las escrituras requieren CSRF. La identidad y el gimnasio se resuelven
en el servidor. Las colecciones aceptan `page` desde 0 y `size` de 1 a 100.

| Ruta bajo `/api/v1` | Permiso y comportamiento |
|---|---|
| `GET /nutrition`, `GET /nutrition/{id}` | El socio ve sus recomendaciones. Propietarios y administradores consultan el catálogo de recomendaciones de su gimnasio y pueden filtrar la lista por `clienteId`. |
| `POST /nutrition` | Propietario o administrador. Recibe `clienteId` y `recomendacion` para un socio activo del gimnasio. |
| `PUT /nutrition/{id}`, `DELETE /nutrition/{id}` | Propietario o administrador. Edita los campos de la recomendación o la elimina. |
| `GET /progress/measurements` | El socio consulta su historial, del más reciente al más antiguo. |
| `PUT /progress/measurements/{date}` | El socio registra o corrige su medición de la fecha ISO. Recibe `pesoKg` y `estaturaMetros`. Rechaza fechas futuras según la zona del gimnasio. |
| `GET /progress/clients/{clientId}` | Lectura individual del historial. Exige el permiso explícito que corresponda al rol y la relación vigente con el socio. |
| `GET /progress/access`, `POST /progress/access`, `DELETE /progress/access/{id}` | El socio consulta, concede o revoca sus permisos. Para conceder, envía `email`, `proposito` y `dias` de 1 a 30. |

Una recomendación contiene `tipoComida`, `calorias`, `proteinasGramos`,
`carbohidratosGramos`, `grasasGramos` y `descripcion` opcional. Los entrenadores
carecen de acceso a estas recomendaciones por su rol.

## Privacidad y concurrencia

- Por defecto, el historial físico solo es visible para el socio. Un permiso es individual,
  de solo lectura y limitado al gimnasio. El socio lo concede indicando al destinatario.
- `COACHING` se concede a un entrenador con una inscripción del socio en una clase asignada.
  Se comprueba esa relación al conceder y en cada lectura.
- `OPERATIONAL_SUPPORT` se concede a un propietario o administrador concreto del gimnasio.
  Tener ese rol por sí solo no da acceso. El permiso vence o puede revocarse antes. Un cambio
  de rol que deje de corresponder al propósito retira el acceso. También se revalida
  que la identidad y la membresía del socio sigan activas.
- MySQL impone una sola medición por socio, gimnasio y fecha. Una escritura simultánea corrige
  peso y estatura juntos, con el último valor confirmado. El historial devuelve el IMC y el
  cambio de peso frente a la medición cronológicamente anterior. El IMC se calcula como kg/m².

## Migración

V9 incorpora `tenant_id`, índices y restricciones de ámbito para alimentación, mediciones y
permisos. Las claves foráneas compuestas impiden unir filas históricas y perfiles de gimnasio,
o vincular perfiles de gimnasios distintos. Las mediciones y recomendaciones históricas
conservan sus IDs y datos. La unicidad diaria se aplica a las filas con gimnasio y preserva
cualquier duplicado histórico. Los paneles heredados solo consultan registros históricos.
