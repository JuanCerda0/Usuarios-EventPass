# Clúster EventPass en AWS Academy

Esta carpeta documenta la preparación inicial del clúster Docker Swarm en `us-east-1` y sus pruebas históricas. El despliegue actual incluye Users, Tickets, Órdenes y Eventos; el flujo SQS/Lambda y el acceso público por API Gateway se documentan en el [README AWS de Tickets](https://github.com/JuanCerda0/Tickets-EventPass/blob/develop/infra/aws/README.md). El laboratorio utiliza `vockey` para SSH y `LabRole`. Las imágenes se publican en ECR privado, sin Docker Hub.

## Recursos de la práctica

- Dos EC2 Amazon Linux 2023, una manager `t3.medium` y una worker `t3.small`, en la misma VPC y zona de disponibilidad. El manager se amplió desde `t3.small` al incorporar los cuatro stacks.
- Un grupo de seguridad compartido para la comunicación privada del clúster. Los puertos de Users y Tickets aceptan el ALB interno y el grupo del clúster, no acceso HTTP directo desde Internet; las bases no publican sus puertos. API Gateway ofrece las rutas externas permitidas.
- ECR privado con repositorios para los cuatro servicios. Cada imagen funcional se etiqueta con el SHA del commit de `develop`; los repositorios usan etiquetas inmutables.
- Cuatro stacks independientes, cada uno con dos réplicas de aplicación y una base persistente. Los volúmenes de las bases quedan en el nodo etiquetado `eventpass_db=true`.

`amazon-linux-docker.sh` se entrega como user data al crear las EC2. Instala Docker Engine, lo inicia y añade `ec2-user` al grupo `docker`. En la primera sesión SSH se usa `sudo docker`; la pertenencia al grupo se aplica a sesiones nuevas.

## Preparar y publicar imágenes

El CD de cada fork publica la imagen automáticamente desde `develop`. Para una publicación manual desde cada repositorio, con AWS CLI y Docker Desktop disponibles:

```sh
aws sts get-caller-identity --region us-east-1
aws ecr get-login-password --region us-east-1 | docker login --username AWS --password-stdin <CUENTA>.dkr.ecr.us-east-1.amazonaws.com
docker build --build-arg VCS_REF=<COMMIT_DEVELOP> -t <CUENTA>.dkr.ecr.us-east-1.amazonaws.com/eventpass-users:<COMMIT_DEVELOP> .
docker push <CUENTA>.dkr.ecr.us-east-1.amazonaws.com/eventpass-users:<COMMIT_DEVELOP>
```

Para Tickets, sustituye el nombre del repositorio de ECR y el commit. La autenticación de ECR usa un token temporal de AWS CLI; no copies el token a un archivo ni al repositorio.

## Iniciar y desplegar el clúster

Conecta por SSH usando el archivo `labsuser.pem` del laboratorio. En el manager, inicia Swarm con la IP privada y asigna la etiqueta de datos mediante `scripts/init-swarm.sh` del repositorio Users. Obtén en el manager `docker swarm join-token worker` y ejecuta el comando resultante en la EC2 worker. Para añadir managers adicionales, usa `docker swarm join-token manager`; el ejemplo de laboratorio mantiene un solo manager, por lo que no ofrece alta disponibilidad del plano de control.

Copia `stack.swarm.yaml`, `scripts/deploy-swarm.sh` y el `.env` local de cada repositorio al manager. Limita los dos `.env` a permisos `600`. La clave JWT de Tickets debe coincidir con la de Users. En el manager, inicia sesión en ECR con Docker CLI y ejecuta `sudo sh scripts/deploy-swarm.sh <URI_ECR:COMMIT>` desde cada repositorio. El script incluye `--with-registry-auth` para que el worker pueda descargar la imagen privada.

Comprueba el despliegue con:

```sh
sudo docker node ls
sudo docker stack services eventpass-users
sudo docker stack services eventpass-tickets
sudo docker service ps eventpass-users_users
sudo docker service ps eventpass-tickets_tickets
```

Prueba registro, login y consultas permitidas por API Gateway. Las rutas internas se verifican desde el clúster o Lambda, con sus credenciales; los puertos de las EC2 no están abiertos para pruebas HTTP públicas directas. El routing mesh de Swarm permite acceder a las réplicas desde los nodos. Para demostrar escalado, usa `sudo docker service scale eventpass-users_users=3` y luego `=2`; repite con Tickets y verifica las respuestas HTTP. La compra durante el escalado de Eventos está registrada en el README AWS de Tickets.

## Persistencia y operación

La base de cada servicio queda en un volumen local del manager etiquetado. Si ese nodo se pierde, los datos no pasan automáticamente al worker. Las réplicas de Users y Tickets sí pueden programarse en ambos nodos. El clúster de dos nodos es una demostración académica de escalado de aplicaciones, no una solución de alta disponibilidad de PostgreSQL.

Las credenciales del laboratorio y la IP pública de las EC2 pueden cambiar al reiniciar la sesión o las instancias. Revalida `aws sts get-caller-identity` y consulta las direcciones con `aws ec2 describe-instances`. Los archivos `.env` no se versionan ni forman parte de la imagen; en este despliegue de práctica sus valores se convierten en variables del servicio Swarm. Detén las EC2 cuando no necesites la demostración para conservar el presupuesto. Los CD reconcilian los recursos de aplicación; la creación inicial de EC2/VPC y la unión de Swarm siguen siendo pasos de preparación del laboratorio.

## Evidencia histórica del CD de Users y Tickets

El manager tiene asociado `LabInstanceProfile` (`LabRole`). Se comprobó que Systems Manager lo reconoce como `Online` y que `AWS-RunShellScript` ejecuta un comando correctamente; la instancia volvió a quedar detenida. Los workflows `cd.yml` de Users y Tickets usan ese canal para desplegar sin abrir SSH a los runners de GitHub.

En el manager están `/opt/eventpass/users/.env` y `/opt/eventpass/tickets/.env`, con permisos `600`, los valores de cada stack y el mismo secreto JWT. Cada fork requiere los secretos temporales de Actions `AWS_ACCESS_KEY_ID`, `AWS_SECRET_ACCESS_KEY` y `AWS_SESSION_TOKEN`, que caducan con la sesión de AWS Academy. Se puede lanzar `CD Users` o `CD Tickets` manualmente desde `develop`; `CD_ENABLED=true` permite también el disparo por push cuando el laboratorio esté listo.

Los stacks usan `restart_policy: any` para que sus servicios vuelvan a iniciarse después de detener y encender las EC2. El CD verifica la etiqueta de imagen solicitada y el estado de la actualización, además de contar las réplicas; así un rollback a una imagen anterior no aparece como despliegue exitoso.

El primer CD de Users publicó la imagen en ECR, pero falló al desplegar porque PostgreSQL había terminado normalmente al detener la EC2 y la política anterior `on-failure` no lo reinició. Tras recuperar las bases y corregir la política, [CD Users](https://github.com/git-john-droid/Usuarios-EventPass/actions/runs/46221566725) y [CD Tickets](https://github.com/git-john-droid/Tickets-EventPass/actions/runs/46221739952) finalizaron correctamente. Los stacks quedaron en `2/2` aplicaciones y `1/1` bases, con las imágenes `a63b5625a4b44e7f57c1922f204ec7bc2342823f` y `724fa457ba8a5ce500a0601d9ba0bd39cd9607dd`. Se probó registro, login, emisión y consulta de ticket por HTTP. Luego se detuvieron ambas EC2. Para la próxima sesión, enciende los nodos y renueva los tres secretos de cada fork antes de ejecutar CD.

También se verificó el disparo automático desde `ci/develop`: [Users CD](https://github.com/git-john-droid/Usuarios-EventPass/actions/runs/46240143551) y [Tickets CD](https://github.com/git-john-droid/Tickets-EventPass/actions/runs/46240310408) publicaron y desplegaron las imágenes de sus commits `4e8c60c` y `cee1507`. Los CI de ambos push pasaron. Después del despliegue se confirmó `2/2` de cada aplicación, `1/1` de cada base y el flujo HTTP registro `201`, login `200`, emisión `201`, consulta `200`. Se eliminó `CD_ENABLED` de ambos forks y se detuvieron las EC2. Los secretos AWS permanecen en los forks, pero caducan con la sesión del laboratorio.

Prueba realizada en el clúster de dos nodos: registro en Users `201`, login `200`, emisión en Tickets con JWT de Users `201` y consulta del ticket desde el segundo nodo `200`. Ambos servicios también escalaron de dos a tres réplicas y volvieron a dos manteniendo respuestas HTTP.
