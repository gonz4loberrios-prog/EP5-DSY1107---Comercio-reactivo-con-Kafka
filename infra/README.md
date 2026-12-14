# AWS VPC y Docker Swarm con Terraform

Terraform para desplegar un entorno demostrativo de Docker Swarm en AWS. La infraestructura incluye una VPC con subnets públicas y privadas, un Application Load Balancer público, un nodo manager administrado por SSM y un Auto Scaling Group (ASG) de workers privados.

El servicio de ejemplo es NGINX. Esta raíz no despliega los componentes funcionales del examen (Kafka, PostgreSQL/RDS, API Gateway, Entra ID, BFF, CRUD ni procesadores); sirve para practicar networking, Swarm, ingress, SSM, balanceo y escalado.

## Arquitectura desplegada

```text
Internet
   │ HTTP :80
   ▼
ALB público ── subnets públicas (2 AZ)
   │ HTTP :8080
   ▼
Swarm ingress ── workers EC2 en subnets privadas (ASG)
   │ overlay/control plane
   └──────────── manager EC2 privado

Subnets privadas ── ruta de salida ── NAT Gateway ── Internet Gateway
```

| Componente | Implementación |
|---|---|
| VPC | CIDR configurable; el ejemplo `10.10.0.0/22` contiene 1.024 direcciones IPv4 totales. DNS support y DNS hostnames habilitados. |
| Zonas de disponibilidad | Primeras dos AZ que AWS devuelve como disponibles en la región elegida. |
| Subnets públicas | Primeros dos bloques generados; IPv4 pública automática habilitada. Contienen el ALB y el NAT Gateway. |
| Subnets privadas | Últimos dos bloques generados; sin IPv4 pública. La ruta por defecto sale por un NAT Gateway compartido. |
| Plan de direccionamiento | Cuatro bloques del mismo tamaño: `ceil(log(4, 2)) = 2` bits adicionales. Con `10.10.0.0/22`, se generan cuatro `/24` (10.10.0.0/24 a 10.10.3.0/24). Cada bloque tiene 256 direcciones totales; AWS reserva 5 por subnet y quedan 251 utilizables. |
| ALB | Application Load Balancer público, listener HTTP :80 y target group HTTP :8080, tipo de target `instance`. |
| Manager | EC2 fija en subnet privada; inicializa Swarm, guarda IP y token en SSM, se drena y crea el servicio NGINX inmediatamente. La tarea queda Pending hasta que un worker se una. |
| Workers | ASG en subnets privadas con Launch Template, Amazon Linux 2023 x86_64 y chequeo ELB; grace period de 30 minutos para bootstrap. |
| Escalado | 1 worker mínimo/deseado, 2 máximo; CPU target tracking opcional a 50 %. El lifecycle hook de terminación da hasta 15 minutos para drenaje; esta demo no usa lifecycle hook de lanzamiento. |
| Administración | Instance profile preexistente indicado por instance_profile_name; SSM Session Manager, sin SSH entrante ni direcciones públicas en las EC2 de Swarm. IMDSv2 es obligatorio. |
| Seguridad de datos | Volúmenes root gp3 cifrados, de 12 GiB, eliminados al terminar la instancia. El token worker se guarda como `SecureString`. |

El manager es un punto único de administración, no tiene alta disponibilidad. Un solo NAT reduce el costo, pero el tráfico de subnets de otra AZ puede cruzar zonas. El listener y la demostración son HTTP sin TLS; no usar como endpoint productivo.

## Requisitos

- Terraform CLI `>= 1.5.0`.
- AWS CLI v2 configurado y autenticado con el perfil indicado en terraform.tfvars.
- Permisos AWS para crear VPC, subnets, tablas y rutas, IGW, NAT Gateway/EIP, grupos de seguridad, ALB/target group/listener, EC2, Launch Template, ASG, política de escalado y lifecycle hook.
- En la cuenta debe existir el instance profile indicado por instance_profile_name con un rol para Systems Manager y Parameter Store. El manager necesita ssm:PutParameter y los workers ssm:GetParameter en /<project_tag>/manager-private-ip y /<project_tag>/worker-token. El rol debe poder descifrar el SecureString.
- Conectividad saliente desde las EC2 privadas mediante NAT para descargar paquetes e imágenes de contenedor. El bootstrap no configura VPC endpoints.
- AWS CLI local para los comandos operativos de esta guía.

No guardes credenciales, archivos de plan, estado ni secretos en el repositorio. El perfil AWS es una configuración local y no se incluye en Terraform.

## Configuración

variables.tf define la interfaz de esta raíz. Las variables sin default son obligatorias; Terraform las lee desde terraform.tfvars o mediante las opciones -var y -var-file.

| Variable | Tipo | Default | Uso |
|---|---:|---|---|
| aws_profile | string | Obligatoria | Perfil local de AWS CLI para el provider y la sesión SSM. |
| aws_region | string | us-east-1 | Región del provider y de los scripts de bootstrap. |
| project_tag | string | Obligatoria | Prefijo de nombres, tags y Parameter Store (/<project_tag>). |
| vpc_cidr | string | Obligatoria | CIDR IPv4 de la VPC; el ejemplo usa /22. |
| instance_profile_name | string | Obligatoria | Instance profile IAM existente con permisos para SSM. |
| instance_type | string | t3.micro | Tipo de EC2 para manager y workers. |
| worker_min_size | number | 1 | Capacidad mínima del ASG. |
| worker_desired_capacity | number | 1 | Capacidad inicial del ASG. |
| worker_max_size | number | 2 | Capacidad máxima del ASG. |
| enable_cpu_target_tracking | bool | true | Habilita target tracking de CPU al 50 %. |

La topología crea dos subnets públicas y dos privadas en dos AZ. El cálculo usa ceil(log(4, 2)) = 2 bits adicionales y genera los índices CIDR 0 a 3 con cidrsubnet. Para 10.10.0.0/22, cada subnet es /24: 256 direcciones totales, 251 utilizables en AWS. Al cambiar el CIDR, revisa el tamaño mínimo admitido por AWS y que no se solape con redes conectadas.

Crea tu configuración local a partir de la plantilla versionada y completa el perfil y el instance profile de tu cuenta:

    cp terraform.tfvars.example terraform.tfvars

terraform.tfvars queda excluido por .gitignore; terraform.tfvars.example se versiona y no contiene credenciales. El prefijo de Parameter Store se deriva de project_tag. Terraform renderiza aws_region y ese prefijo en ambos scripts de user-data mediante templatefile, manteniéndolos coherentes con el provider y el output ssm_parameter_prefix.

## Despliegue

```bash
aws sts get-caller-identity --profile YOUR_PROFILE
terraform init
terraform fmt -check -recursive
terraform validate
terraform plan --out=tfplan --var-file=terraform.tfvars
terraform apply tfplan
```

Revisa el plan antes de aplicarlo, sobre todo los recursos con costo horario. El manager crea el servicio en Swarm antes de que llegue el worker; su tarea queda Pending hasta que un worker se una. Así el ASG no depende de que el manager observe un worker antes de crear la tarea que hará saludable el target del ALB. El ASG usa una grace period de 30 minutos.

El estado es local porque esta configuración no declara un backend remoto. No compartas ni subas `terraform.tfstate`, `terraform.tfstate.backup`, `tfplan`, `.terraform/` ni archivos con credenciales. Para trabajo colaborativo configura un backend remoto con cifrado, control de acceso y bloqueo de estado antes de que varias personas apliquen cambios.

## Outputs

| Output | Descripción |
|---|---|
| `aws_region` | Región efectiva del despliegue. |
| `vpc_id` | ID de la VPC. |
| `public_subnet_ids` / `private_subnet_ids` | IDs de las subnets por tier. |
| `nat_gateway_public_ip` | IP pública del NAT Gateway. |
| `frontend_url` | URL HTTP vigente del ALB para NGINX. |
| `manager_instance_id` | ID de la EC2 manager. |
| `worker_asg_name` | Nombre del ASG de workers. |
| `worker_lifecycle_hook_name` | Nombre del lifecycle hook de terminación. |
| `ssm_manager_command` | Comando para abrir una sesión SSM con el manager. |
| `ssm_parameter_prefix` | Prefijo de SSM Parameter Store derivado de project_tag. |

Consulta los valores con:

```bash
terraform output
terraform output -raw frontend_url
terraform output -raw ssm_manager_command
```

Usa el DNS nativo del ALB. AWS mantiene ese DNS asociado a las direcciones vigentes del balanceador. Para un dominio propio, crea un Alias de Route 53 hacia el ALB; no fijes sus IP actuales en registros A. El ALB es el punto de entrada de aplicación público. El NAT está en una subnet pública para permitir egress iniciado por las EC2 privadas; no es un endpoint de entrada de la aplicación.

## Flujo de bootstrap y tráfico

1. `main.tf` obtiene dos AZ disponibles y consulta la AMI más reciente de Amazon Linux 2023 x86_64.
2. El módulo `terraform-aws-modules/vpc/aws` crea las cuatro subnets, IGW, NAT y rutas. Se fija la versión del módulo en `6.9.0`.
3. `compute.tf` crea los grupos de seguridad. El SG de Swarm permite HTTP :8080 solo desde el SG del ALB; los puertos de control/overlay de Swarm solo se permiten entre instancias con ese SG.
4. El manager inicializa Swarm, publica IP/token en SSM, se drena y crea la especificación NGINX de inmediato. Si aún no hay workers, la tarea queda Pending y no recibe tráfico.
5. El ASG lanza el worker en subnets privadas. Su bootstrap revisa el estado local de Swarm, obtiene parámetros SSM, ejecuta join y espera a que el nodo quede active; si una unión queda pending, no repite el comando mientras sigue en curso.
6. Cuando el worker queda Ready, Swarm agenda NGINX en ese nodo; el target del ALB pasa a healthy cuando el puerto publicado responde al health check.
7. El ASG registra las EC2 en el target group al lanzarlas. El ALB marca saludable el target cuando responde el health check y enruta HTTP :80 a :8080; el routing mesh lleva la petición a la tarea.

Comprueba el bootstrap con SSM en el manager: docker node ls debe mostrar al manager como Drain y al worker como Ready/Active; docker service ls debe mostrar frontend con 1/1 réplicas. El target del ALB debe estar healthy y frontend_url debe responder HTTP 200.

## Verificación y operación

Abre frontend_url y confirma HTTP 200. Si falla, inspecciona /var/log/user-data.log y journalctl -u docker en manager/worker; revisa el estado local con docker info y los nodos/servicio desde el manager.

```bash
docker node ls
docker service ls
docker service ps frontend
docker service inspect frontend --format '{{json .Endpoint.Spec.Ports}}'
```

Para solicitar dos workers inmediatamente (sin esperar el umbral de CPU):

```bash
aws autoscaling set-desired-capacity \
  --profile YOUR_PROFILE \
  --region "$(terraform output -raw aws_region)" \
  --auto-scaling-group-name "$(terraform output -raw worker_asg_name)" \
  --desired-capacity 2
```

El segundo worker debe registrarse en el Swarm y en el target group del ALB. Confirma el estado desde `docker node ls`, `docker service ps frontend` y la consola de EC2/Target Groups. Devuelve el ASG a una capacidad menor cuando termines para evitar costo innecesario.

### Drenaje manual durante scale-in

El lifecycle hook detiene la terminación en `Terminating:Wait` hasta 900 segundos. Antes de que venza, identifica la instancia que termina y, desde SSM en el manager, drena su nodo:

```bash
docker node ls
docker node update --availability drain <INSTANCE_ID_WORKER>
docker service ps frontend
```

Cuando las tareas se hayan reubicado, completa el hook desde el equipo local:

```bash
aws autoscaling complete-lifecycle-action \
  --profile <YOUR_PROFILE> \
  --region "$(terraform output -raw aws_region)" \
  --lifecycle-hook-name "$(terraform output -raw worker_lifecycle_hook_name)" \
  --auto-scaling-group-name "$(terraform output -raw worker_asg_name)" \
  --lifecycle-action-result CONTINUE \
  --instance-id <INSTANCE_ID_WORKER>
```

Una vez terminada la EC2, elimina su referencia residual del manager:

```bash
docker node rm <INSTANCE_ID_WORKER>
```

Si el hook vence, su acción predeterminada es continuar con la terminación; el drenaje debe completarse dentro del plazo.

## Destrucción

Captura los datos de región y prefijo antes de destruir, ya que el output de Terraform puede dejar de estar disponible al quedar el estado vacío. Sustituye YOUR_PROFILE por el perfil de AWS de terraform.tfvars:

```bash
AWS_REGION=$(terraform output -raw aws_region)
SSM_PREFIX=$(terraform output -raw ssm_parameter_prefix)
terraform destroy
aws ssm delete-parameters \
  --profile YOUR_PROFILE \
  --region "$AWS_REGION" \
  --names "$SSM_PREFIX/manager-private-ip" "$SSM_PREFIX/worker-token"
```

Verifica que el ALB, NAT Gateway, EIP, ASG, manager, instancias worker y volúmenes hayan sido eliminados. El ASG y los targets pueden tardar unos minutos en terminar. Los parámetros se eliminan explícitamente porque no son recursos gestionados por esta raíz Terraform.

## Estructura

```text
.
├── compute.tf             # SG, EC2 manager, ALB, target group, listener, LT, ASG y escalado
├── main.tf                # data sources, locals y módulo VPC
├── outputs.tf             # IDs, URL y comandos operativos
├── user_data/
│   ├── manager.sh.tftpl   # bootstrap parametrizado y servicio NGINX
│   └── worker.sh.tftpl    # bootstrap parametrizado y unión del worker
├── terraform.tfvars.example # plantilla sin credenciales
├── variables.tf           # parámetros configurables
└── versions.tf            # versiones de Terraform/provider y provider AWS
```

---
> **Extensión EP5:** esta carpeta parte del laboratorio del curso y agrega subnets de datos aisladas, lifecycle hook de lanzamiento, RDS, Kafka ×2, ALB interno + VPC Link + API Gateway JWT, CloudFront, ECR y parámetros SSM. Las subnets ahora son seis /25 (2 AZ × pública/aplicación/datos). Ver el `README.md` de la raíz.
