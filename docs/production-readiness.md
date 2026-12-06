# Preparación para producción de RITUNEX

## Arquitectura y alcance

React y TypeScript se sirven como archivos estáticos. El proxy del mismo origen sirve `/api/v1` desde Spring Boot 4 y Java 21. MySQL 8.4 aplica Flyway antes de que Hibernate valide el esquema. La sesión global es una cookie HttpOnly y SameSite=Lax. Las escrituras requieren CSRF. El cliente envía `X-Fortiva-Tenant` y el servidor contrasta el encabezado con el gimnasio de la sesión. En producción, la cookie requiere HTTPS.

| Superficie | Reglas verificadas en código y suites |
| --- | --- |
| Acceso, CSRF, recuperación e invitaciones | Contraseñas BCrypt, rotación de ID de sesión al iniciar, tokens de un uso e invalidación por versión de credenciales. Límites por minuto en MySQL para inicio, recuperación e invitaciones. |
| Plataforma | Rol y versión verificados en cada solicitud. TOTP adicional de 15 minutos, código aceptado una sola vez, límite de 5 solicitudes por minuto, auditoría transaccional y separación de las membresías operativas. |
| Socios y entrenadores | Directorios para gestión. Perfiles propios y datos mínimos de alumnos autorizados. Las relaciones de MySQL llevan ámbito de gimnasio. |
| Clases, planes y suscripciones | Inscripciones con reglas de elegibilidad y cupos sobre transacciones. Los contratos conservan importe y acceso a clases. Los beneficios históricos registrados están separados del catálogo. |
| Rutinas y nutrición | Filtros por rol y gimnasio. El entrenador opera sobre alumnos autorizados. Nutrición administrativa por socio y consulta propia del socio. |
| Progreso físico | El socio puede consultar y registrar sus mediciones. Un entrenador necesita tanto asignación como consentimiento vigente. Revocación y cambio de gimnasio descartan los datos de las vistas compartidas. |
| Reportes, avisos y CSV | Gestión del gimnasio. Agregados por gimnasio y sin mediciones privadas. Los avisos SMTP conservan estados para conciliar entregas inciertas. |
| Pagos y asistencia | COP exacto, idempotencia, bloqueo de suscripción, llave única de ingreso abierto y correcciones auditadas. Un QR canjeado solo puede reconciliar el ingreso existente durante una ventana corta y por el mismo socio. |
| Rutas heredadas | Sesión y servicios separados. Conservan las comprobaciones de ámbito de las entregas previas. Deben permanecer fuera del proxy público mientras se define su retiro. |

La prueba integral usa identidades ficticias de los cinco roles y recorre alta de gimnasio, vinculaciones, perfil de socio y entrenador, plan, suscripción, pago, QR, rutina, nutrición, fallo de red y suspensión con una sesión abierta. Comprueba paneles representativos a 320, 768 y 1440 px. Los endpoints de los módulos se ejercitan también en la suite existente de integración. Las dimensiones automatizadas detectan desbordamiento. La inspección visual manual de formularios secundarios, navegadores móviles reales y compatibilidad con lectores de pantalla queda pendiente.

## Configuración

| Variable | Entorno y significado |
| --- | --- |
| `SPRING_PROFILES_ACTIVE` | `prod` para validar esquema y habilitar políticas de producción. `dev` para desarrollo local. |
| `DB_URL`, `DB_USER`, `DB_PASSWORD` | JDBC, usuario y secreto de MySQL. Usar un usuario de migración separado del de ejecución en producción y TLS verificado para una conexión externa. |
| `MYSQL_ROOT_PASSWORD` | Solo para iniciar MySQL del Compose local. |
| `COOKIE_SEGURA`, `SESSION_TIMEOUT` | Cookie segura por defecto y expiración por inactividad de 30 minutos. Solo desactivar la cookie segura en loopback HTTP. |
| `FORWARD_HEADERS_STRATEGY` | `none` por defecto. Configurar la estrategia y el rango de proxies confiables de Tomcat en una red que impida el acceso directo al backend. El proxy debe reemplazar los encabezados reenviados. |
| `FORTIVA_PLATFORM_TOTP_SEEDS` | JSON que asocia correos normalizados de operadores ya autorizados con secretos únicos Base64 de al menos 20 bytes. Inyectar mediante un gestor de secretos. Nunca usarlo como variable de Vite ni versionarlo. |
| `RITUNEX_API_TARGET`, `RITUNEX_PORT` | API de Vite en desarrollo y puerto de loopback de Compose. |
| `FORTIVA_NOTICES_ENABLED` | Habilita el trabajador de notificaciones cuando el SMTP seguro está configurado. |
| `SPRING_MAIL_HOST`, `SPRING_MAIL_PORT`, `SPRING_MAIL_USERNAME`, `SPRING_MAIL_PASSWORD` | Transporte SMTP. Configurar autenticación, TLS, remitente y timeouts en el servicio elegido. |
| `ADMIN_EMAIL`, `ADMIN_PASSWORD` | Aprovisionamiento heredado. Mantener vacíos para operación SaaS. |

El operador asigna el rol global por un procedimiento controlado y configura un secreto único en su autenticador TOTP SHA-1, seis dígitos y paso de 30 segundos. Base64 representa los bytes en el servidor y Base32 representa los mismos bytes en un autenticador. No reutilizar secretos entre operadores ni comunicarlos por correo. Ante pérdida del dispositivo, retirar el rol o desactivar la identidad, incrementar su versión de credenciales y aprovisionar un secreto distinto tras verificar a la persona por un canal independiente. El procedimiento requiere acceso de operación al almacén de secretos.

Para ejecutar el entorno de prueba, proveer contraseñas desechables y ejecutar `docker compose up --build`. `http://127.0.0.1:5179` es el punto de entrada local. Los endpoints `/api/v1/health/live` y `/api/v1/health/ready` devuelven 204 sin datos. Readiness devuelve 503 si MySQL no responde. Consultar los registros del backend y proxy sin habilitar trazas de cuerpos o encabezados de autenticación.

## Respaldo y restauración

1. Usar una cuenta dedicada de respaldo y TLS con verificación. Exportar MySQL con `mysqldump --single-transaction --set-gtid-purged=OFF` durante una ventana sin cambios de esquema. No poner contraseñas en argumentos.
2. Cifrar el respaldo, restringir el acceso, registrar checksum y conservarlo fuera del host. La copia incluye información privada de gimnasios.
3. Restaurar primero en MySQL 8.4 aislado. Verificar la suma, validar Flyway, comparar conteos y relaciones por gimnasio y ejecutar las comprobaciones de pagos, asistencia y privacidad.
4. Reiniciar el entorno restaurado con avisos desactivados. Conciliar avisos sin confirmar antes de reactivar el trabajador. Las sesiones deben volver a autenticarse y es necesario comprobar las versiones de credenciales.
5. Antes de una actualización real, acordar y ensayar los objetivos de recuperación y pérdida de datos con el operador. No editar archivos de migración aplicados.

## Auditoría de dependencias

El inventario Maven de ejecución se revisa con `mvn dependency:list -DincludeScope=runtime -DoutputFile=target/dependencies.txt` y `python scripts/audit-maven-runtime.py target/dependencies.txt`. Solo se envían nombres y versiones públicas a OSV. Se fijaron Jackson 2.21.7, Log4j 2.25.5 y Tomcat 10.1.59, versiones que corrigen los avisos de esas dependencias en el inventario original.

La línea anterior de Spring Framework 6.2.19 tenía avisos para determinadas formas de renderizar errores HTML, flujos SSE con fragmentos y vistas XSLT. El parche de esa línea requiere soporte Enterprise. La versión candidata usa Framework 7.0.11 desde Maven Central y la matriz de revalidación indica qué quedó corregido. [Aviso de errores HTML](https://spring.io/security/cve-2026-59281/) [Aviso de SSE](https://spring.io/security/cve-2026-47890/) [Aviso de XSLT](https://spring.io/security/cve-2026-47884/)

## Decisión de salida y riesgos pendientes

- **Bloqueante para salida pública.** No se ha probado un entorno de producción con TLS, proxies confiables, secretos gestionados, SMTP, respaldo externo y restauración. Compose es una referencia de desarrollo y CI con red interna.
- **Bloqueante para múltiples réplicas de backend.** La sesión permanece en memoria. MySQL comparte límites y revocación, pero se necesita un almacén compartido de sesiones o un diseño de afinidad y recuperación probado.
- **Pendiente.** Validar límites con tráfico realista detrás del proxy y completar el escaneo del sistema operativo de las imágenes. La revisión npm en CI consulta vulnerabilidades conocidas y falla para severidad alta.
- **Pendiente.** Completar la auditoría visual manual de todas las pantallas y los flujos OAuth global de Google, WebAuthn, reaprovisionamiento y administración avanzada de dispositivos. TOTP protege la administración global, pero una llave de seguridad es preferible para operaciones de alto riesgo.
- **Opciones de arquitectura.** Compose sirve para reproducir el entorno en una máquina o runner. En un hosting de contenedores se requieren TLS y persistencia MySQL. Con frontend estático separado se necesita un proxy de mismo origen hacia el backend o un diseño explícito de cookies, CORS y CSRF verificado antes de producción.

## Revalidación de la versión candidata

La rama de endurecimiento migra a Spring Boot 4.1.3 y conserva Java 21. El BOM público incluye Spring Framework 7.0.11, Spring Security 7.1.3, Hibernate 7.4.15.Final, Flyway 12.4.0 y el conector MySQL 26.10.0. La base de pruebas sigue en MySQL 8.4. No se añadió ninguna migración al esquema. Jackson 3 mantiene los valores predeterminados de serialización de la API anterior y las pruebas se ejecutan con Testcontainers 2.0.5 y los módulos de prueba de Boot 4. El registro administrativo heredado conserva su protección y usa la redirección relativa de Security 7.

| Aviso o grupo | Estado | Aplicabilidad y evidencia |
| --- | --- | --- |
| CVE-2026-59281 | Resuelto | El aviso cubría el renderizado de errores HTML en ciertas configuraciones. La versión de Framework instalada supera la primera versión pública corregida. [Aviso oficial](https://spring.io/security/cve-2026-59281/) |
| CVE-2026-47890 | Resuelto | Afectaba ciertos flujos SSE con fragmentos. La aplicación no usa ese flujo y el componente quedó actualizado. [Aviso oficial](https://spring.io/security/cve-2026-47890/) |
| CVE-2026-47884 | Resuelto | Afectaba vistas XSLT. RITUNEX no registra esas vistas y el componente quedó actualizado. [Aviso oficial](https://spring.io/security/cve-2026-47884/) |
| Avisos previos de Jackson, Log4j y Tomcat | Resueltos en el inventario | El nuevo escaneo no devolvió avisos en las 113 dependencias Maven de ejecución. npm se revisa por separado en CI. |
| Imagen del frontend y proxy | Remediación y reescaneo | La primera imagen mostró 9 críticos y 96 altos, incluidos parches disponibles en Nginx, OpenSSL, curl y paquetes Alpine. Actualizar Alpine redujo el total a 33, pero quedaron 6 críticos y 13 altos en Nginx 1.28. La imagen pasa a Nginx 1.30.8 con el repositorio oficial vigente y conserva su ejecución sin privilegios. El informe Trivy por imagen verifica el resultado. |
| Imagen de MySQL 8.4 | Pendiente de evaluación para salida pública | La primera auditoría registró 2 críticos y 33 altos. Los críticos son CVE-2026-144304 en certifi y CVE-2025-68121 en la biblioteca estándar de Go de gosu. Los avisos altos también incluyen cryptography, pyOpenSSL y urllib3. Hay componentes auxiliares y de arranque además del servidor SQL. El hallazgo de una dependencia no confirma que la ruta vulnerable se use en RITUNEX. Compose mantiene MySQL en red privada y la copia se restauró en una instancia sin red. |
| Imagen de backend | 0 altos o críticos en el primer escaneo | Se registraron 133 medios y 12 bajos. El inventario Maven independiente y el informe de imagen conservan alcances diferentes. |

El entorno de CI exige HTTPS en el proxy de prueba. Curl verifica el certificado efímero y los atributos `Secure`, `HttpOnly` y `SameSite=Lax`. La excepción de confianza de Playwright solo se activa para su certificado efímero. El servidor ignora encabezados reenviados por defecto. Si se usa la estrategia nativa, configurar `TRUSTED_PROXY_REGEX` para los proxies autorizados, bloquear el acceso directo y comprobar que el proxy descarta encabezados reenviados del cliente. El límite por IP depende de que ese borde esté bien configurado. Los límites por cuenta se comparten en MySQL y la sesión sigue alojada en memoria por réplica.

El ensayo de recuperación de CI exporta la base ficticia tras el recorrido Playwright y restaura el SQL en una segunda instancia MySQL 8.4 sin red y con almacenamiento temporal. Compara 11 conteos y 11 checksums, valida Flyway y comprueba relaciones de pagos y asistencia. El respaldo ficticio se elimina al terminar. Los requisitos de un respaldo operativo cifrado y una restauración fuera del entorno de producción se mantienen.

El recorrido visual incluye las pantallas principales y formularios de socios, entrenadores, clases, planes, suscripciones, rutinas, nutrición, reportes, pagos, asistencia y perfil con datos ficticios de cinco roles. Comprueba navegación por teclado, ausencia de desbordamiento móvil y cambio de tema. El resultado automatizado no sustituye la evaluación con lectores de pantalla y dispositivos reales, ni una revisión manual de todos los estados secundarios.

## Control final de publicación

La configuración inicial contempla una réplica de backend. Consulta el [inventario de 35 hallazgos de MySQL, imágenes fijadas y control de publicación](image-security.md) para los requisitos y riesgos residuales.
