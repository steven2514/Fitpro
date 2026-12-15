# Entrenamiento activo de MEMBER

## Alcance

El PR #28 se integró en `main` antes de crear `feat/ritunex-active-workout`. V16 añade las sesiones, el registro idempotente de comandos y un índice de rendimiento privado. El módulo de rutinas asignadas conserva sus permisos y sus operaciones. El portal incorpora una entrada **Entrenar** y enlaces desde las rutinas.

La interfaz toma como referencias funcionales el registro rápido, la separación entre objetivos y resultados y la consulta del rendimiento previo. Usa los componentes y el tema de RITUNEX. [Registro de entrenamiento en Hevy](https://help.hevyapp.com/hc/en-us/articles/35361530647959-How-to-Log-a-Workout-in-the-Hevy-App-Step-by-Step-Guide) · [Strong](https://www.strong.app/)

## Persistencia, concurrencia y privacidad

- Las rutas resuelven la identidad y la membresía activa del servidor. El gimnasio seleccionado se comprueba con `X-Fortiva-Tenant`. Los recursos se consultan siempre con propietario y gimnasio. No se exponen a otros socios, personal del gimnasio ni al rol global Super Admin.
- `workout_session` conserva un snapshot JSON del origen que ninguna escritura del diario actualiza. El origen personal incluye el día y la revisión. Las rutinas asignadas se leen por las reglas de acceso existentes y conservan los objetivos prescritos. Se admiten hasta 200 ejercicios por sesión y 200 series registrables por ejercicio. Si una rutina histórica prescribe más series, el objetivo original queda visible en el snapshot.
- La clave única de MySQL sobre gimnasio, socio y una columna generada permite una sola sesión abierta. Las transiciones y las ediciones se hacen en una transacción con bloqueo de fila y revisión en el UPDATE. Una revisión obsoleta obtiene 409. Se registra una clave de solicitud por socio y gimnasio, con huella del comando. Repetir exactamente una petición devuelve la sesión ya registrada.
- La duración total y el tiempo efectivo se calculan con marcas UTC del servidor. El efectivo suma períodos en marcha. Se indexan solo series completadas de sesiones finalizadas, incluidas las finalizadas anticipadamente. Las aproximaciones y las efectivas se resumen por separado. Las series por duración nunca aportan volumen kg·rep.
- La identidad del ejercicio usa el ID de catálogo cuando está disponible, el UUID del ejercicio personal para entradas manuales de rutina y el ID de la fila asignada cuando el origen histórico carece de un enlace de catálogo. En entrenamiento libre, un nombre manual se normaliza dentro de su medida para recuperar el último registro. Los ejercicios duplicados de catálogo comparten referencia histórica y conservan ocurrencias distintas. Renombrar una entrada de rutina personal preserva su UUID. Sustituir durante la sesión crea una nueva ocurrencia; el snapshot original conserva la anterior.
- El navegador serializa el guardado automático, muestra pendientes y reusa el mismo comando cuando se pierde la respuesta. El servidor no acepta una revisión antigua. El socio puede revisar el borrador visible antes de descartarlo y cargar la versión remota. Los datos privados pendientes viven en memoria, sin Local Storage ni IndexedDB. La pantalla advierte al recargar o cerrar con cambios pendientes. Un cierre forzado sin conexión puede descartar cambios que MySQL aún no confirmó. La sesión recuperada incluye todo lo confirmado.
- Notas de bienestar y rendimiento no se incluyen en las vistas de otros roles. Una sesión cancelada no participa en el rendimiento. No hay recomendaciones de continuar ante síntomas.

## Operaciones

| Método | Ruta bajo `/api/v1/workout-sessions` |
| --- | --- |
| POST | `/` inicia con origen, día opcional y clave idempotente |
| GET | `/current` recupera la sesión abierta |
| GET | `/` lista las últimas 30 sesiones finalizadas |
| GET | `/{id}` obtiene snapshot, diario y resumen cuando corresponde |
| POST | `/{id}/commands` guarda, pausa, reanuda, finaliza o cancela |
| GET | `/{id}/previous/{exercise}` obtiene el último rendimiento del ejercicio dentro del mismo gimnasio |

Quedan fuera el temporizador profesional de descanso, estadísticas avanzadas, fotos y PWA.
