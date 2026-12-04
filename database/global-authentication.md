# Autenticación global y acceso a gimnasios

V4 amplía `global_identity` con un hash BCrypt y una versión de credenciales. Crea tablas para
vínculos legados, vínculos OIDC, recuperación e invitaciones. La migración no copia credenciales ni
crea identidades o permisos a partir del correo. Los perfiles operativos mantienen su login y roles
existentes durante la transición.

## Contrato REST

Todas las rutas de la tabla se encuentran bajo `/api/v1/auth`. La sesión usa una cookie HttpOnly
del servidor y guarda el contexto global en un atributo independiente del contexto legado. Con
HTTPS, usa el perfil `prod`. Los clientes web deben enviar cookies, solicitar `GET /csrf` y
enviar el token en el encabezado indicado para cualquier POST. El inicio de sesión rota el ID de
sesión e invalida el token CSRF anterior. Solicita un token nuevo después de iniciar sesión.

| Método y ruta | Entrada y resultado |
|---|---|
| `GET /csrf` | Devuelve `headerName` y `token`. |
| `POST /login` | `email`, `password`. Persiste la sesión global. |
| `POST /logout` | Cierra la sesión global. |
| `GET /gyms` | Enumera las membresías autorizadas de la identidad. |
| `POST /gym`, `GET /gym` | Selecciona por `slug` o consulta la selección. Devuelve ID, slug, zona y rol actuales. |
| `POST /invitations` | `email`, `role`. Un propietario o administrador del gimnasio seleccionado puede invitar como `TRAINER` o `MEMBER`. |
| `POST /invitations/accept` | `token` y `password` para una cuenta nueva. Una identidad existente debe iniciar sesión con la cuenta destinataria. |
| `POST /legacy-links` | `source` (`CLIENTE`, `ADMIN` o `ENTRENADOR`), `legacyId` y la contraseña del perfil legado. Requiere sesión global. |
| `POST /password/forgot` | `email`. Respuesta aceptada genérica y envío asíncrono. |
| `POST /password/reset` | `token`, `password`. Consume el código y revoca las sesiones globales anteriores. |

El API devuelve una respuesta de error con estado HTTP y, para errores de controlador, detalles
sanitizados. Las rutas operativas existentes no reciben autoridades de una sesión global. Las
credenciales globales se revalidan en cada petición. La suspensión de una identidad invalida su
versión de sesión, y el servicio comprueba de nuevo el estado del gimnasio y de la membresía
al resolver el ámbito. El límite local por IP sirve para una instancia. Antes de un piloto con
réplicas, configura límites compartidos, proxies de confianza y SMTP seguro.

Las invitaciones vencen a las 24 horas. El backend almacena el hash del código y el rol a conceder.
La aceptación verifica que el emisor siga autorizado y no cambia una membresía existente.
La recuperación global vence a los 30 minutos. Ambos códigos viajan en el cuerpo de la petición.
Los tokens globales solo se entregan al buzón por correo y su consumo y el cambio asociado se
confirman en la misma transacción. Evita registrar cuerpos de peticiones en proxies, trazas o APM.
Los enlaces legados siguen usando su URL existente. Redacta el segmento de token de
`/recuperar/*` en los registros de acceso.

## Adopción de cuentas y OIDC

El enlace legado acredita de nuevo la contraseña del perfil y guarda el par tipo e ID como
referencia única. No transfiere roles, membresías, datos operativos ni credenciales. Las cuentas
sin contraseña legada requieren un proceso posterior de verificación asistida.

El servicio interno OIDC usa exclusivamente emisor y sujeto verificados para buscar el enlace.
El callback global de Google queda pendiente. Debe verificar firma, audiencia, emisor, nonce y
estado mediante Spring Security y ligar cualquier operación de vinculación a una sesión global
que la haya iniciado. El correo del ID token no decide qué identidad ni qué permisos recibe.
Para Flutter queda pendiente el flujo OIDC nativo con PKCE. El contrato actual usa cookies y CSRF.

Para el primer propietario de cada gimnasio, el aprovisionamiento administrativo debe verificar
por separado la identidad y el derecho operativo al rol `GYM_OWNER`. El operador registra esa
membresía y permite al usuario establecer su contraseña mediante recuperación global. Los
formularios públicos no pueden crear propietarios, administradores ni superadministradores.
