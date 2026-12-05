# RITUNEX web

## Desarrollo local

Requiere Node.js 24 y npm. Desde este directorio, ejecutar `npm ci` y `npm run dev`. Abrir http://127.0.0.1:5173/app/acceso. Vite reenvía `/api/v1` a Spring Boot en `http://127.0.0.1:8080`. Para otro puerto, definir `RITUNEX_API_TARGET` en `.env.local` y reiniciar Vite. Mantener los servicios en loopback.

Para iniciar sesión, levantar el backend con Java 21, una instancia MySQL 8.4 de desarrollo aislada, Flyway y usuarios ficticios con membresías activas. En HTTP local, configurar la cookie Secure según el perfil de desarrollo. Mantener la configuración de producción y sus cookies fuera de la demo. Si el backend no está disponible, la pantalla de acceso puede revisarse y las pruebas de componentes usan respuestas simuladas.

## Verificación

`npm run typecheck`, `npm test` y `npm run build`. GitHub Actions ejecuta estas comprobaciones en un trabajo separado de Maven y MySQL.

El logotipo de acceso se conserva byte por byte a partir del SVG original «Conexión que impulsa». El favicon reutiliza el trazado exacto de su símbolo dentro de un recorte cuadrado. Los iconos de controles proceden de Lucide y Manrope se sirve con la aplicación.

`src/api/http.ts` adjunta el CSRF a las operaciones de escritura y exige un slug para solicitudes de gimnasio. Las consultas privadas incorporan el slug en sus claves y se descartan al cambiar de gimnasio. Los conflictos de contexto requieren confirmación manual. El backend sigue validando permisos en cada operación.
