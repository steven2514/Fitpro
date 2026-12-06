# Seguridad de las imágenes de RITUNEX

El inventario reproduce los 35 hallazgos de severidad alta o crítica del PR #26. Las versiones corregidas corresponden al aviso que Trivy cita en el informe original. Una versión corregida de una dependencia Python puede existir sin que Oracle la haya incorporado a su paquete de MySQL Shell.

| Aviso | Severidad | Componente y versión afectada | Primera versión corregida por rama según Trivy | Aplicabilidad |
| --- | --- | --- | --- | --- |
| [CVE-2026-144304](https://avd.aquasec.com/nvd/cve-2026-144304) | Crítica | certifi 2026.2.25 | 2026.10.18 | Python auxiliar |
| [CVE-2026-69247](https://avd.aquasec.com/nvd/cve-2026-69247) | Alta | cryptography 46.0.5 | 50.0.0 | Python auxiliar |
| [CVE-2026-69249](https://avd.aquasec.com/nvd/cve-2026-69249) | Alta | cryptography 46.0.5 | 49.0.0 | Python auxiliar |
| [GHSA-537c-gmf6-5ccf](https://github.com/advisories/GHSA-537c-gmf6-5ccf) | Alta | cryptography 46.0.5 | 48.0.1 | Python auxiliar |
| [CVE-2026-27459](https://avd.aquasec.com/nvd/cve-2026-27459) | Alta | pyOpenSSL 25.3.0 | 26.0.0 | Python auxiliar |
| [CVE-2026-44431](https://avd.aquasec.com/nvd/cve-2026-44431) | Alta | urllib3 2.6.3 | 2.7.0 | Python auxiliar |
| [CVE-2026-44432](https://avd.aquasec.com/nvd/cve-2026-44432) | Alta | urllib3 2.6.3 | 2.7.0 | Python auxiliar |
| [CVE-2026-97687](https://avd.aquasec.com/nvd/cve-2026-97687) | Alta | urllib3 2.6.3 | 2.8.0 | Python auxiliar |
| [CVE-2026-97689](https://avd.aquasec.com/nvd/cve-2026-97689) | Alta | urllib3 2.6.3 | 2.8.0 | Python auxiliar |
| [CVE-2025-68121](https://avd.aquasec.com/nvd/cve-2025-68121) | Crítica | stdlib v1.24.6 | 1.24.13, 1.25.7, 1.26.0-rc.3 | gosu · crypto/tls |
| [CVE-2025-61726](https://avd.aquasec.com/nvd/cve-2025-61726) | Alta | stdlib v1.24.6 | 1.24.12, 1.25.6 | gosu · golang |
| [CVE-2025-61729](https://avd.aquasec.com/nvd/cve-2025-61729) | Alta | stdlib v1.24.6 | 1.24.11, 1.25.5 | gosu · crypto/x509 |
| [CVE-2026-111943](https://avd.aquasec.com/nvd/cve-2026-111943) | Alta | stdlib v1.24.6 | 1.26.10, 1.27.3 | gosu · crypto/x509 |
| [CVE-2026-25679](https://avd.aquasec.com/nvd/cve-2026-25679) | Alta | stdlib v1.24.6 | 1.25.8, 1.26.1 | gosu · net/url |
| [CVE-2026-27145](https://avd.aquasec.com/nvd/cve-2026-27145) | Alta | stdlib v1.24.6 | 1.25.11, 1.26.4 | gosu · crypto/x509 |
| [CVE-2026-32280](https://avd.aquasec.com/nvd/cve-2026-32280) | Alta | stdlib v1.24.6 | 1.25.9, 1.26.2 | gosu · crypto/x509 |
| [CVE-2026-32281](https://avd.aquasec.com/nvd/cve-2026-32281) | Alta | stdlib v1.24.6 | 1.25.9, 1.26.2 | gosu · crypto/x509 |
| [CVE-2026-32283](https://avd.aquasec.com/nvd/cve-2026-32283) | Alta | stdlib v1.24.6 | 1.25.9, 1.26.2 | gosu · crypto/tls |
| [CVE-2026-33811](https://avd.aquasec.com/nvd/cve-2026-33811) | Alta | stdlib v1.24.6 | 1.25.10, 1.26.3 | gosu · net |
| [CVE-2026-33814](https://avd.aquasec.com/nvd/cve-2026-33814) | Alta | stdlib v1.24.6 | 1.25.10, 1.26.3 | gosu · net/http/internal/http2 |
| [CVE-2026-33818](https://avd.aquasec.com/nvd/cve-2026-33818) | Alta | stdlib v1.24.6 | 1.25.13, 1.26.6, 1.27.0-rc.3 | gosu · encoding/asn1 |
| [CVE-2026-39820](https://avd.aquasec.com/nvd/cve-2026-39820) | Alta | stdlib v1.24.6 | 1.25.10, 1.26.3 | gosu · net/mail |
| [CVE-2026-39821](https://avd.aquasec.com/nvd/cve-2026-39821) | Alta | stdlib v1.24.6 | 1.25.13, 1.26.6, 1.27.0-rc.3 | gosu · golang.org/x/net/idna |
| [CVE-2026-39822](https://avd.aquasec.com/nvd/cve-2026-39822) | Alta | stdlib v1.24.6 | 1.25.12, 1.26.5, 1.27.0-rc.2 | gosu · golang |
| [CVE-2026-39836](https://avd.aquasec.com/nvd/cve-2026-39836) | Alta | stdlib v1.24.6 | 1.25.10, 1.26.3 | gosu · Windows, imagen Linux |
| [CVE-2026-42499](https://avd.aquasec.com/nvd/cve-2026-42499) | Alta | stdlib v1.24.6 | 1.25.10, 1.26.3 | gosu · net/mail |
| [CVE-2026-42504](https://avd.aquasec.com/nvd/cve-2026-42504) | Alta | stdlib v1.24.6 | 1.25.11, 1.26.4 | gosu · mime |
| [CVE-2026-56853](https://avd.aquasec.com/nvd/cve-2026-56853) | Alta | stdlib v1.24.6 | 1.25.13, 1.26.6, 1.27.0-rc.3 | gosu · net/http |
| [CVE-2026-56858](https://avd.aquasec.com/nvd/cve-2026-56858) | Alta | stdlib v1.24.6 | 1.25.13, 1.26.6, 1.27.0-rc.3 | gosu · html/template |
| [CVE-2026-56859](https://avd.aquasec.com/nvd/cve-2026-56859) | Alta | stdlib v1.24.6 | 1.25.13, 1.26.6, 1.27.0-rc.3 | gosu · encoding/xml |
| [CVE-2026-56860](https://avd.aquasec.com/nvd/cve-2026-56860) | Alta | stdlib v1.24.6 | 1.25.13, 1.26.6, 1.27.0-rc.3 | gosu · net/url |
| [CVE-2026-56862](https://avd.aquasec.com/nvd/cve-2026-56862) | Alta | stdlib v1.24.6 | 1.25.13, 1.26.6, 1.27.0-rc.3 | gosu · crypto/tls |
| [CVE-2026-78667](https://avd.aquasec.com/nvd/cve-2026-78667) | Alta | stdlib v1.24.6 | 1.26.9, 1.27.2 | gosu · net/http |
| [CVE-2026-78669](https://avd.aquasec.com/nvd/cve-2026-78669) | Alta | stdlib v1.24.6 | 1.26.9, 1.27.2 | gosu · net/http |
| [CVE-2026-97031](https://avd.aquasec.com/nvd/cve-2026-97031) | Alta | stdlib v1.24.6 | 1.26.9, 1.27.2 | gosu · crypto/tls |

**gosu.** El entrypoint oficial lo invoca para abandonar privilegios de root y ejecutar MySQL con su usuario. El código upstream resuelve el usuario y grupos locales y ejecuta el proceso con las credenciales resultantes. RITUNEX no entrega a ese binario tráfico HTTP, TLS o DNS, correo, plantillas ni XML. La detección de una versión vulnerable del runtime de Go no acredita el uso de cada ruta en ese ejecutable. CVE-2026-39836 corresponde a Windows y las imágenes evaluadas son Linux. En vez de excluir detecciones por alcance, la imagen candidata recompila gosu 1.20 desde el commit fijado, con Go 1.27.3 y los módulos verificados por el servicio público de sumas de Go. Se verifica el cambio de usuario en la compilación y el arranque de MySQL en las pruebas.

**Python auxiliar.** MySQL Shell se distribuye con la imagen y se conserva completo. El backend usa JDBC y las comprobaciones y la recuperación usan los binarios de MySQL. El dictamen operativo depende también de si se utiliza MySQL Shell y de las entradas, certificados y conexiones que recibe. La candidata actualiza las cuatro distribuciones Python desde PyPI con hashes fijados. La compilación verifica importaciones y versiones dentro de MySQL Shell y CI usa ese mismo programa para consultar el historial de Flyway. Es una adaptación temporal de la imagen que debe reevaluarse cuando Oracle incorpore dependencias corregidas. El registro de excepciones sigue vacío.

**Alternativas oficiales.** El registro Docker Hub devolvió el mismo índice SHA-256 para `mysql:8.4`, `mysql:8.4.13` y `mysql:8.4.13.1`. El catálogo oficial no ofrece una variante Debian de 8.4.13.1. Oracle Container Registry distribuye una imagen Community Server distinta, fijada a `8.4.13.1@sha256:c01dbe11c31f1a0c417eac202afbfba98b2a6fdbfd023eabe4f50c326f1ff55c` para la comparación. Trivy registró 74 hallazgos altos y cero críticos en la alternativa: incluía paquetes de Oracle Linux 9.8 y dependencias Python de MySQL Shell. La variante oficial de Docker Hub parte de Oracle Linux 9.9. Solo los informes de la candidata efectivamente probada determinan la aptitud de la publicación.

**Control de publicación.** El trabajo `Release security gate` requiere Maven, frontend y E2E, y falla ante informes ausentes o ante cualquier hallazgo alto o crítico de las tres imágenes de ejecución sin excepción vigente. Se ejecuta en PR, main, etiquetas de versión y ejecución manual. Los JSON de Trivy se publican íntegros, también cuando el control falla. La publicación debe depender de ese resultado para el commit exacto. No hay excepciones registradas.

Una excepción requiere revisión humana y un registro en `security/image-exceptions.json` con `image`, `image_id`, `target`, `id`, `package`, `installed`, `justification`, `mitigation`, `approved_by`, `approval_reference` y `expires_on` (fecha UTC AAAA-MM-DD). La referencia debe apuntar a una revisión del repositorio que apruebe expresamente el alcance y la fecha. El script valida el formato de la referencia y el alcance exacto. La revisión de autenticidad y del contenido de la aprobación corresponde a los mantenedores. Una reconstrucción, cambio de versión o vencimiento requiere volver a evaluar la excepción.

**Lanzamiento inicial.** Una réplica del backend utiliza sesiones en memoria. Un reinicio exige iniciar sesión de nuevo. MySQL comparte estado y límites por cuenta. Mantener MySQL en una red privada, bloquear accesos directos al backend, validar TLS y los proxies confiables en el entorno final, y conservar copias cifradas con un ensayo de restauración. CI ejecuta la restauración sin red con el ID exacto del contenedor de origen. El digest de un índice de imagen fija su origen y plataforma; imágenes propias se deben identificar también por su digest una vez construidas. El escaneo debe repetirse en el entorno objetivo cuando cambie plataforma, digest o base de avisos.

Fuentes y evidencia: [Informe Trivy original](https://github.com/steven2514/Fitpro/actions/runs/47707334343/artifacts/16010809989), [imagen oficial de Docker Hub](https://hub.docker.com/_/mysql), [documentación de MySQL sobre imágenes Community](https://dev.mysql.com/doc/refman/8.4/en/docker-mysql-getting-started.html), [gosu upstream](https://github.com/tianon/gosu/tree/29b939aa5bd4dc588af765b8248f6e39150d2565), [versiones corregidas de Go](https://go.dev/doc/devel/release).
