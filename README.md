# acceso-api — Backend Spring Boot

API REST del sistema de control de acceso del Parque del Café: valida el ingreso de empleados de
concesionarios (por cédula), registra visitantes y genera reportes en Excel.

## Cómo funciona la autorización de empleados

Un empleado puede entrar si cumple las tres condiciones (ver `IngresoService`):

1. El empleado está **activo**.
2. Su **concesionario** está activo.
3. El **ARL del concesionario está vigente**.

El ARL se maneja por concesionario, no por empleado:

- El administrador lo activa con el botón del concesionario (`POST /api/concesionarios/{id}/arl/activar`).
- Queda vigente hasta el **día límite de pago** del siguiente mes, que depende de los dos últimos dígitos del
  NIT y del calendario de días hábiles y festivos de Colombia (`ArlVigenciaService`, `CalendarioHabilColombia`). En la empresa **el sábado cuenta como día hábil** (lunes a sábado sin festivos; se cambia con la constante `SABADO_ES_HABIL`):
  00-07 → 2.º día hábil, 08-14 → 3.º, … 94-99 → 16.º.
- Se compara contra la fecha de hoy en cada validación, así que se vence solo, sin tareas programadas.
  Para volver a habilitarlo, el admin lo activa de nuevo.

## Requisitos previos
- Java 17
- Maven
- MySQL. El esquema se crea con los scripts `.sql` de la raíz (`ddl-auto=none`: Hibernate no toca la base).
  Los `migracion-*.sql` son el historial de cambios; el más reciente es `migracion-arl-por-concesionario.sql`.

## Correrlo
1. Configura `src/main/resources/application.properties` (en producción: `DB_URL`, `DB_USERNAME`,
   `DB_PASSWORD` y `JWT_SECRET` como variables de entorno).
2. `mvn spring-boot:run` → la API queda en `http://localhost:8080`.

## Endpoints principales

| Método | Ruta | Quién | Descripción |
|---|---|---|---|
| POST | `/api/auth/login` | público | Login, devuelve el token JWT |
| GET | `/api/ingreso/validar/{cedula}` | público | Valida si la cédula puede ingresar y registra el intento |
| GET | `/api/ingreso/historial`, `/api/ingreso/dentro` | público | Historial y personas dentro hoy |
| GET | `/api/ingreso/calendario`, `/api/ingreso/calendario/exportar` | ADMIN | Calendario mensual por concesionario y su Excel |
| GET | `/api/concesionarios` | público | Lista con el estado del ARL (`arlActiva`, `arlVigenteHasta`, `proximoDiaLimite`) |
| POST/PUT/DELETE | `/api/concesionarios` | ADMIN | Crear, editar, eliminar |
| POST | `/api/concesionarios/{id}/arl/activar` y `/desactivar` | ADMIN | Activar o apagar el ARL de un concesionario |
| GET | `/api/empleados` | público | Listar empleados (`?concesionarioId=`) |
| POST/PUT/DELETE | `/api/empleados` | ADMIN | Crear, editar, eliminar |
| POST | `/api/empleados/{id}/cambiar-concesionario` | ADMIN | Mueve un empleado a otro concesionario (`{ "concesionarioId": n }`) |
| POST | `/api/empleados/cargar-lista` | ADMIN | Carga masiva (Excel) de la lista de empleados de un concesionario |
| POST | `/api/visitas/ingreso`, `/api/visitas/{id}/salida` | público | Ingreso y salida de visitantes |
| GET | `/api/visitas/activas` | público | Visitantes que siguen dentro |

### Excel de carga de empleados
Hoja `Plantilla`, tres columnas obligatorias: `cedula`, `nombre` y `concesionario_nit`.
El NIT de cada fila debe coincidir con el del concesionario elegido al subir el archivo. Una cédula
que ya pertenece a otro concesionario se rechaza. Quien no aparezca en el archivo no se desactiva.

## Limpieza automática del historial
`LimpiezaHistorialService` borra ingresos y visitas con más de 14 días (conserva el último movimiento de
cada empleado y las visitas abiertas). Corre a las 3:00 a.m. y también cada vez que la aplicación arranca.