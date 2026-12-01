# Microservicio Users — EventPass

Users administra las cuentas y la autenticación de EventPass. Registra compradores, crea cuentas STAFF mediante una clave de provisión, inicia sesión y emite JWT para que las solicitudes autenticadas puedan ser reconocidas por los demás servicios.

Este repositorio contiene solo el microservicio Users. Cada microservicio mantiene sus propios datos. En la compra desplegada, Órdenes publica un mensaje en SQS y una Lambda coordina la reserva en Eventos, la emisión en Tickets y el estado final de Órdenes; Users aporta la identidad del comprador mediante JWT.

## Qué hace

- Registra compradores con rol `COMPRADOR` asignado por el servidor.
- Crea cuentas `STAFF` mediante un endpoint protegido por una clave de provisión.
- Normaliza los correos a minúsculas y evita correos duplicados.
- Guarda contraseñas como hashes BCrypt; nunca devuelve el hash en las respuestas.
- Autentica con correo y contraseña y entrega un JWT firmado.
- Permite consultar y actualizar el perfil de la cuenta autenticada.
- Permite desactivar una cuenta sin borrar físicamente su fila de la base de datos.
- Valida JWT en sus rutas protegidas y responde con errores JSON consistentes.

El servicio no lista cuentas ni permite cambiar el rol desde el endpoint de perfil. Tampoco administra eventos, órdenes ni tickets.

## Especificaciones técnicas

| Componente | Especificación |
|---|---|
| Java | 21 |
| Spring Boot | 4.1.1 |
| Construcción | Maven Wrapper |
| Aplicación | Spring Web MVC, Spring Security, Spring Data JPA y Bean Validation |
| Base de datos | PostgreSQL |
| Tokens | JWT firmado con HMAC, usando JJWT 0.13.0 |
| Puerto local | 8080 (configurable con `SERVER_PORT`) |

Los componentes administrados por Spring reciben sus dependencias por constructor, señalado explícitamente con `@Autowired`.

La API usa el prefijo `/api/v1`. Las contraseñas se procesan con BCrypt. El JWT incluye emisor `eventpass-users`, el id de usuario en `sub`, los claims `email` y `rol`, y las fechas `iat` y `exp`. La duración predeterminada es de 3600 segundos.

## Endpoints

Todas las rutas están bajo `http://localhost:8080` durante el desarrollo local.

| Método | Ruta | Autenticación | Descripción |
|---|---|---|---|
| `POST` | `/api/v1/usuarios` | No | Registra un comprador. |
| `POST` | `/api/v1/usuarios/staff` | Clave de provisión | Crea una cuenta STAFF controladamente. |
| `POST` | `/api/v1/auth/login` | No | Autentica y devuelve un JWT. |
| `GET` | `/api/v1/usuarios/me` | Bearer JWT | Consulta el perfil autenticado. |
| `PATCH` | `/api/v1/usuarios/me` | Bearer JWT | Actualiza nombre y/o correo propios. |
| `DELETE` | `/api/v1/usuarios/me` | Bearer JWT | Desactiva la cuenta propia (borrado lógico). |

### Ejemplos de uso

#### Registrar un comprador

`POST /api/v1/usuarios`

```json
{
  "nombre": "Ana Pérez",
  "email": "ana@example.com",
  "contrasena": "una-clave-segura"
}
```

Responde `201 Created` con los datos públicos del usuario.

#### Crear una cuenta STAFF

`POST /api/v1/usuarios/staff`, con el encabezado `X-Staff-Provision-Key` igual a `STAFF_PROVISION_KEY` configurada localmente:

```json
{
  "nombre": "Personal EventPass",
  "email": "staff@example.com",
  "contrasena": "una-clave-segura"
}
```

El rol se establece en el servidor. La clave no va en el JSON. Este mecanismo sirve para la provisión controlada del proyecto; antes de exponerlo en un entorno real se debe definir un proceso administrativo de provisión y proteger la credencial adecuadamente.

#### Iniciar sesión

`POST /api/v1/auth/login`

```json
{
  "email": "ana@example.com",
  "contrasena": "una-clave-segura"
}
```

Responde `200 OK` con `token`, `tipo` (`Bearer`), `expiraEnSegundos` y `usuario`:

```json
{
  "token": "<JWT>",
  "tipo": "Bearer",
  "expiraEnSegundos": 3600,
  "usuario": {
    "id": 1,
    "nombre": "Ana Pérez",
    "email": "ana@example.com",
    "rol": "COMPRADOR",
    "activo": true
  }
}
```

Credenciales incorrectas o una cuenta inactiva responden `401 Unauthorized`.

#### Consultar perfil

`GET /api/v1/usuarios/me` con `Authorization: Bearer <JWT>`. Responde `200 OK` con el perfil actual.

#### Actualizar perfil

`PATCH /api/v1/usuarios/me` con `Authorization: Bearer <JWT>`. Se debe enviar al menos un campo:

```json
{
  "nombre": "Ana Pérez",
  "email": "ana.nueva@example.com"
}
```

`nombre` y `email` son opcionales por separado. El rol y el estado no se pueden editar aquí. Un correo ya ocupado responde `409 Conflict`; datos inválidos o un body sin campos editables responden `400 Bad Request`.

#### Desactivar cuenta

`DELETE /api/v1/usuarios/me` con `Authorization: Bearer <JWT>`. Responde `204 No Content` y deja la cuenta inactiva, sin borrarla físicamente. Las cuentas inactivas no pueden iniciar sesión ni consultar su perfil.

### Respuestas de error

Los errores de validación y de negocio tienen esta forma general:

```json
{
  "codigo": "EMAIL_YA_REGISTRADO",
  "mensaje": "Ya existe una cuenta registrada con ese correo",
  "errores": {}
}
```

| Estado | Uso habitual |
|---|---|
| `400 Bad Request` | Validación fallida o solicitud PATCH sin campos editables. |
| `401 Unauthorized` | Credenciales inválidas, sesión/JWT inválido o clave de provisión incorrecta. |
| `409 Conflict` | Correo ya registrado. |

## Flujo propio de Users

```mermaid
sequenceDiagram
    actor Comprador
    participant API as Cliente o BFF
    participant Users
    participant DB as PostgreSQL de Users
    Comprador->>API: Envía datos de registro
    API->>Users: POST /api/v1/usuarios
    Users->>DB: Valida unicidad y guarda hash BCrypt
    DB-->>Users: Usuario COMPRADOR activo
    Users-->>API: 201 + perfil público
    Comprador->>API: Inicia sesión
    API->>Users: POST /api/v1/auth/login
    Users->>DB: Busca correo y verifica contraseña/estado
    DB-->>Users: Usuario activo
    Users-->>API: 200 + JWT firmado
    API-->>Comprador: Sesión con token Bearer
```

Para consultar o modificar `/api/v1/usuarios/me`, el cliente envía el JWT en `Authorization`. Users verifica firma, emisor y expiración, obtiene el id desde `sub` y confirma el estado actual de la cuenta al consultar o actualizar el perfil.

La desactivación evita nuevos inicios de sesión y el acceso al perfil de Users. No revoca inmediatamente un JWT ya emitido en los otros microservicios: si estos validan los tokens localmente, podrían aceptarlo hasta su expiración. La revocación inmediata requeriría acordar un mecanismo adicional entre servicios.

## Flujo integrado con los demás microservicios

Users no invoca a Eventos, Ordenes ni Tickets para registrar o autenticar. El cliente o BFF obtiene un JWT de Users y lo presenta al usar operaciones protegidas. Cada servicio que acepte ese JWT debe verificar su firma, emisor y expiración con la configuración acordada; no debería confiar solo en los campos que envíe el cliente. Como esta implementación usa firma HMAC, los servicios que validen tokens necesitan la misma clave JWT secreta, entregada por configuración local y nunca guardada en Git.

El recorrido de compra acordado es:

```mermaid
sequenceDiagram
    actor Comprador
    participant BFF as Cliente o BFF
    participant Users
    participant Gateway as API Gateway
    participant Ordenes
    participant SQS
    participant Lambda
    participant Eventos
    participant Tickets
    Comprador->>BFF: Inicia sesión
    BFF->>Gateway: POST /api/v1/auth/login
    Gateway->>Users: Autenticación
    Users-->>BFF: JWT + usuarioId y rol
    Comprador->>BFF: Solicita comprar entradas
    BFF->>Gateway: POST /api/v1/ordenes + JWT
    Gateway->>Ordenes: Compra autenticada
    Ordenes->>Ordenes: Guarda orden PENDIENTE y outbox
    Ordenes-->>BFF: 202 + orden PENDIENTE
    Ordenes->>SQS: Publica ORDEN_PENDIENTE
    SQS->>Lambda: Entrega mensaje
    Lambda->>Ordenes: Consulta orden persistida
    Lambda->>Eventos: POST /api/v1/interno/eventos/{id}/reservas
    Eventos-->>Lambda: Reserva o AFORO_INSUFICIENTE
    alt Aforo reservado
        Lambda->>Tickets: POST /api/v1/interno/emisiones
        Tickets-->>Lambda: Tickets emitidos
        Lambda->>Ordenes: PATCH estado EMITIDA
    else Sin aforo
        Lambda->>Ordenes: PATCH estado RECHAZADA
    end
    BFF->>Gateway: GET /api/v1/ordenes/{id} + JWT
    Gateway->>Ordenes: Consulta autenticada
    Ordenes-->>BFF: Estado final
```

Órdenes acepta la compra sin esperar la reserva ni la emisión. SQS entrega el trabajo a Lambda, que usa rutas internas con clave de servicio y actualiza el estado final de la orden. El comprador consulta después su orden y sus tickets por API Gateway. Users aporta identidad, credenciales y rol; STAFF valida códigos de acceso en Tickets. La prueba externa completa está documentada en el [README AWS de Tickets](https://github.com/JuanCerda0/Tickets-EventPass/blob/develop/infra/aws/README.md).

### Responsabilidad y propiedad de datos

| Servicio | Datos que administra |
|---|---|
| Users | Usuarios, credenciales, roles y estado de cuenta. |
| Eventos | Eventos, aforo y reservas. |
| Ordenes | Comprador, evento, cantidad y estado de la compra. |
| Tickets | Códigos emitidos, orden asociada, comprador y estado de uso. |

Cada servicio accede a su propia base de datos. Los servicios no consultan directamente las tablas de los otros.

## Ejecutar en entorno local

### Requisitos

- JDK 21.
- Docker Desktop con Docker Compose para levantar PostgreSQL local, o una instancia PostgreSQL compatible.
- Git para clonar el repositorio.

No se requiere instalar Maven por separado: el repositorio incluye Maven Wrapper.

### 1. Configurar variables locales

Desde la raíz del repositorio, crea `.env` a partir del ejemplo solo si todavía no existe:

```powershell
if (-not (Test-Path .env)) { Copy-Item .env.example .env }
```

Si ya tienes un `.env`, consérvalo y actualiza ahí `DB_URL`, `DB_PASSWORD` y `DB_HOST_PORT`; no lo sobrescribas.

Variables reconocidas:

| Variable | Uso | Predeterminado |
|---|---|---|
| `DB_URL` | URL JDBC de PostgreSQL. | `jdbc:postgresql://localhost:5433/eventpass_users` |
| `DB_USERNAME` | Usuario de PostgreSQL. | `postgres` |
| `DB_PASSWORD` | Contraseña local de PostgreSQL. | `users_local_dev` en el ejemplo |
| `DB_HOST_PORT` | Puerto publicado en el host para PostgreSQL. | `5433` |
| `SERVER_PORT` | Puerto HTTP. | `8080` |
| `JWT_SECRET_BASE64` | Clave Base64 para firmar/verificar JWT; debe representar al menos 256 bits. | Sin valor; obligatoria |
| `JWT_EXPIRATION_SECONDS` | Vigencia del JWT. | `3600` |
| `STAFF_PROVISION_KEY` | Clave para crear cuentas STAFF; mínimo 32 caracteres. | Sin valor; obligatoria |

`.env` está excluido de Git. Los valores de contraseña incluidos son solo para desarrollo local; puedes cambiarlos, pero usa el mismo `DB_PASSWORD` en la aplicación y en Compose. No compartas ni subas `.env`. Para generar secretos locales puedes usar un administrador de contraseñas o herramientas criptográficas del sistema.

### 2. Levantar PostgreSQL con Docker Compose

El Compose crea únicamente la base `eventpass_users` y la publica en `127.0.0.1:5433`. El volumen `eventpass-users-postgres-data` conserva los datos al detener el contenedor.

```powershell
docker compose -f compose.postgres.yaml up -d
docker compose -f compose.postgres.yaml ps
```

Este archivo levanta la base de datos, no la aplicación Users. Para detener PostgreSQL sin borrar su volumen:

```powershell
docker compose -f compose.postgres.yaml down
```

### 3. Iniciar la aplicación

En Windows, desde la raíz del repositorio:

```powershell
.\mvnw.cmd spring-boot:run
```

La API queda disponible en `http://localhost:8080` (o el puerto definido en `SERVER_PORT`). Hibernate está configurado con `ddl-auto=update` para facilitar el desarrollo local; antes de un despliegue real se deben usar migraciones de esquema y definir configuración segura de producción.

### 4. Probar

Se pueden probar las rutas con Postman. Comienza registrando un comprador, inicia sesión y copia el `token` de la respuesta. Para las rutas `/api/v1/usuarios/me`, usa el encabezado `Authorization: Bearer <token>`. La desactivación es lógica y no se revierte iniciando sesión; usa una cuenta desechable para probar `DELETE`.

### Pruebas automatizadas independientes

Desde la raíz del repositorio, ejecuta `.\mvnw.cmd test`. La prueba inicia Users con una base H2 en memoria y credenciales exclusivamente de prueba; comprueba registro, login, consulta de perfil y rechazo de una consulta sin token. No requiere levantar PostgreSQL, Tickets, Órdenes ni Eventos. Para comprobar el comportamiento con PostgreSQL real, usa el Compose y Postman descritos arriba.

### Ejecutar Users y PostgreSQL en contenedores

Con Docker Desktop activo y `.env` configurado como en el paso 1, desde la raíz del repositorio:

```powershell
docker compose -f compose.postgres.yaml -f compose.app.yaml up -d --build
docker compose -f compose.postgres.yaml -f compose.app.yaml ps
```

La API queda en `http://localhost:8080`. `compose.app.yaml` se combina con `compose.postgres.yaml`: el primero añade Users y el segundo mantiene la base propia. Dentro de la red de Compose se usa `postgres:5432`, aunque desde el host la base sigue en `127.0.0.1:5433`. La URL JDBC del `.env` sirve para ejecutar Java en el host; el Compose la reemplaza solo dentro del contenedor.

Para detener ambos servicios sin borrar el volumen de PostgreSQL:

```powershell
docker compose -f compose.postgres.yaml -f compose.app.yaml down
```

El Dockerfile compila con JDK 21 y ejecuta con JRE 21 Alpine; separa las capas de dependencias y aplicación para aprovechar la caché. La imagen corre con UID 10001, sin permisos de root. Compose añade filesystem de solo lectura, `/tmp` temporal y elimina capacidades Linux. `.dockerignore` excluye `.env`, tests, resultados de compilación y metadatos locales del contexto de build. Las variables se cargan en el contenedor al iniciarlo; no se incorporan a la imagen. Para esta práctica se puede conservar la contraseña simple del ejemplo en un `.env` local, sin subir ese archivo a Git. La clave JWT debe seguir cumpliendo el mínimo de 256 bits y `STAFF_PROVISION_KEY` el mínimo de 32 caracteres.

### Desplegar Users con Docker Swarm

`stack.swarm.yaml` es distinto del Compose local: usa una imagen ya construida, una red overlay y dos réplicas de Users. PostgreSQL tiene una réplica y un volumen local fijado al nodo con la etiqueta `eventpass_db=true`; no se publica su puerto. El archivo local `compose.postgres.yaml` se conserva para desarrollar sin Swarm.

En el primer nodo manager Linux, con Docker Engine instalado, inicia el clúster usando su IP privada:

```sh
sh scripts/init-swarm.sh <IP_PRIVADA_MANAGER>
```

El script asigna la etiqueta de la base al manager. Para añadir un worker, obtén el comando en el manager con `docker swarm join-token worker` y ejecútalo en el worker. Para añadir otro manager, usa `docker swarm join-token manager`; conserva la etiqueta `eventpass_db=true` solo en el nodo que posee el volumen de PostgreSQL. No guardes ni compartas los tokens de unión. Los puertos `2377/tcp`, `7946/tcp+udp` y `4789/udp` deben permitir tráfico entre nodos dentro de la red privada; `8080/tcp` permite probar la API desde el origen autorizado.

En el manager, desde este repositorio y con `.env` local configurado, despliega una imagen disponible en todos los nodos:

```sh
sh scripts/deploy-swarm.sh <URI_IMAGEN_USERS>
docker stack services eventpass-users
docker service ps eventpass-users_users
```

El URI puede apuntar a un registro privado como Amazon ECR. Antes de desplegar, inicia sesión en ese registro con Docker CLI; esto no requiere una sesión de Docker Hub en Docker Desktop. En un Swarm de un solo nodo donde ya existe `eventpass-users:local`, puedes omitir el URI y ejecutar `sh scripts/deploy-swarm.sh` para probar sin publicar la imagen. El script carga `.env` en su propio proceso y no lo incorpora a la imagen. No ejecutes `docker stack config` en una terminal compartida: expande las variables configuradas.

Para demostrar escalado y comprobar que la API responde:

```sh
docker service scale eventpass-users_users=3
docker stack services eventpass-users
docker service scale eventpass-users_users=2
```

El stack se elimina con `docker stack rm eventpass-users`. El volumen de PostgreSQL queda en el nodo etiquetado. Este despliegue de práctica mantiene una sola base: si se pierde ese nodo, la base no tiene conmutación automática. La alta disponibilidad de datos requeriría PostgreSQL administrado o almacenamiento compartido. Usuarios y Tickets se despliegan como stacks separados, cada uno con su base propia.

La topología y los pasos específicos de AWS Academy están en [infra/aws/README.md](infra/aws/README.md).

### Integración continua

`.github/workflows/ci.yml` se activa al publicar `develop`. En un runner Ubuntu 24.04 configura Java 21, ejecuta `./mvnw verify` con las pruebas independientes y construye la imagen Docker. Usa caché Maven, permisos de repositorio de solo lectura y revisiones fijas de las acciones oficiales.

También puede iniciarse manualmente desde la pestaña Actions del fork, seleccionando `CI Users` y la rama `develop`.

Para ejecutar CI durante el laboratorio, `develop` también se publica en el [fork de git-john-droid](https://github.com/git-john-droid/Usuarios-EventPass), configurado localmente como remoto `ci`. `origin` sigue siendo el repositorio de entrega; las ramas feature permanecen locales.

### Despliegue continuo (CD)

`.github/workflows/cd.yml` está preparado para ejecutarse en el fork. Repite `mvnw verify`, construye una imagen etiquetada con el SHA completo del commit y la publica en ECR. Si el manager está encendido, usa Systems Manager Run Command para actualizar `stack.swarm.yaml` y `scripts/deploy-swarm.sh` en `/opt/eventpass/users`, desplegar en Swarm y esperar Users `2/2` y PostgreSQL `1/1`. El archivo `.env` debe existir previamente en ese directorio del manager; el workflow no lo almacena ni lo envía.

El stack usa `restart_policy: any` para recuperar aplicación y PostgreSQL tras reiniciar una EC2. El CD comprueba también que la imagen solicitada sea la que Swarm conserva y que la actualización no haya terminado en rollback.

En cada sesión de AWS Academy hay que renovar en el fork los secretos de Actions `AWS_ACCESS_KEY_ID`, `AWS_SECRET_ACCESS_KEY` y `AWS_SESSION_TOKEN`. El workflow puede iniciarse manualmente en `develop`. Para permitir que también se ejecute al publicar `develop`, configura la variable de Actions `CD_ENABLED=true` cuando el laboratorio esté listo. Si el manager está apagado, una ejecución automática publica la imagen y omite el despliegue; una ejecución manual informa el problema.

La ejecución manual [CD Users](https://github.com/git-john-droid/Usuarios-EventPass/actions/runs/46221566725) completó Maven, ECR, SSM y Swarm con la imagen `a63b5625a4b44e7f57c1922f204ec7bc2342823f`. Users quedó `2/2` y PostgreSQL `1/1`. Junto con Tickets se probó registro `201`, login `200`, emisión `201` y consulta `200` desde nodos distintos. Las EC2 se detuvieron tras la prueba. El disparo automático por push sigue desactivado mientras el laboratorio está apagado.

Para demostrar CD desde un push, enciende ambos nodos, renueva los secretos AWS del fork y activa `CD_ENABLED` con `gh variable set CD_ENABLED --body true -R git-john-droid/Usuarios-EventPass`. Publica `develop` en el remoto `ci`, revisa que el workflow termine con la imagen del commit publicado y desactiva el disparo con `gh variable delete CD_ENABLED -R git-john-droid/Usuarios-EventPass` antes de detener el laboratorio.

Esto se probó con el [CI](https://github.com/git-john-droid/Usuarios-EventPass/actions/runs/46240143594) y [CD](https://github.com/git-john-droid/Usuarios-EventPass/actions/runs/46240143551) disparados por el push de `4e8c60cb8206af234968ef123e828ba136e8f33f`: ambos pasaron y Swarm ejecutó esa imagen con Users `2/2` y PostgreSQL `1/1`. `CD_ENABLED` se eliminó después de la prueba.

## Información del proyecto

- Puerto local coordinado: Users `8080`; Tickets `8081`.
- La comunicación acordada entre servicios es HTTP/REST y JSON.
- Users conserva un despliegue independiente. La API Gateway `https://mgwgf1bfod.execute-api.us-east-1.amazonaws.com` expone registro, login y perfil propio mediante un ALB interno; las operaciones de perfil requieren JWT validado por una Lambda autorizadora y de nuevo por Users. La provisión de STAFF y Actuator no tienen ruta externa. El acceso CIDR directo a `8080` se retiró; ALB y el clúster mantienen acceso privado. Desde el Gateway se registraron compradores y se iniciaron sesiones para las órdenes reales `4` y `5`, que cruzaron SQS y la Lambda consumidora. Configuración y prueba reproducible: `Tickets-EventPass/infra/aws/README.md` en el espacio de trabajo.
- Contrato de referencia del equipo (documento mantenido fuera de este repositorio): `Contrato_Comunicacion_EventPass.md`.
- Los cambios funcionales se integran primero en `develop`; `main` se reserva para versiones/releases.

Para administrar los cuatro microservicios juntos en Swarm, el repositorio Tickets incluye `scripts/deploy-all-aws-ssm.py`: muestra un plan y, con `--apply`, reconcilia los stacks de Users, Tickets, Eventos y Órdenes que ya están instalados en `/opt/eventpass`. En el laboratorio, Users quedó `2/2` distribuido entre manager y worker y PostgreSQL `1/1` tras esa ejecución. Cada stack conserva su `.env` y volumen independiente.
