# Comercio reactivo con Kafka — DSY1107 EP5

Un cliente arma un carrito y confirma la compra. La venta queda **PENDING** en PostgreSQL y pasa por **dos microservicios Kafka independientes** (validación y negocio). Termina **PROCESSED** o **REJECTED**. El panel muestra **solo** ventas PROCESSED.

## Arquitectura

```mermaid
flowchart LR
  U[Navegador] -- HTTPS --> CF[CloudFront] --> ALB[ALB público<br/>subnets públicas]
  ALB -- :8080 --> FE[frontend<br/>Swarm]
  U -- login PKCE --> ENTRA[Microsoft Entra ID]
  U -- access token --> APIGW[API Gateway HTTP API<br/>JWT authorizer]
  APIGW -- VPC Link --> ALBI[ALB interno] -- :8081 --> BFF[bff]
  BFF --> CRUD[crud-service]
  CRUD -- PENDING + outbox<br/>misma transacción --> RDS[(RDS PostgreSQL<br/>subnets de datos aisladas)]
  CRUD -- relay outbox --> RAW[[ventas-raw]]
  RAW --> VAL[ms-validador]
  VAL -- válido --> VALD[[ventas-validadas]]
  VAL -- inválido --> DLQ[[ventas-raw-dlq]]
  VAL -- inválido --> REJ[[ventas-rechazadas]]
  VALD --> NEG[ms-procesamiento<br/>Kafka Streams]
  NEG -- dedup eventId + reglas --> PROC[[ventas-procesadas]]
  NEG -- regla de negocio --> REJ
  NEG -- ventana eventTime --> AGG[[ventas-agregadas]]
  PROC & REJ & AGG --> CRUD
```

| Capa | Subnets (2 AZ) | Ruta por defecto | Qué contiene |
|---|---|---|---|
| Pública | 10.10.0.0/25, 10.10.0.128/25 | 0.0.0.0/0 → **IGW** | ALB público, NAT Gateway |
| Privada de aplicación | 10.10.1.0/25, 10.10.1.128/25 | 0.0.0.0/0 → **NAT** | Swarm manager, workers (ASG), Kafka ×2, ALB interno, ENIs del VPC Link |
| Privada de datos | 10.10.2.0/25, 10.10.2.128/25 | **ninguna** (solo `local`) | RDS PostgreSQL |

Las EC2 se administran por **SSM Session Manager**. No hay SSH ni IP pública en ninguna EC2.

## Estructura

| Carpeta | Qué es |
|---|---|
| `frontend/` | SPA (carrito, mis solicitudes, panel procesadas, identidad). MSAL con Auth Code + PKCE |
| `bff/` | Spring Boot. Valida el JWT otra vez, aplica autorización contextual (`oid`) y arma el contrato de las vistas |
| `crud-service/` | Spring Boot + JPA + Flyway. Catálogo, ventas, **Outbox**, consumo de resultados |
| `ms-validador/` | Spring Kafka. Esquema, tipos y reglas básicas → validadas / DLQ / rechazadas |
| `ms-procesamiento/` | Kafka Streams. Dedupe por `eventId`, reglas de negocio, ventanas por `eventTime` |
| `deploy/` | `stack.yml` de Swarm y monitoreo (Prometheus, Grafana, kafka-exporter) |
| `infra/` | Terraform: base del laboratorio extendida (ver `infra/README.md` y abajo) |
| `scripts/` | build/push a ECR, creación de topics, despliegue en el manager, herramientas de demo |
| `docs/` | ADR, contrato de eventos, topics, Entra ID, guion de defensa |

## Paso a paso

### 0. Probar en tu PC (opcional, ~5 min)
```powershell
docker compose -f docker-compose.local.yml up --build
```
Frontend en http://localhost:8080 (sin login), Kafka UI en http://localhost:8090. Sirve para verificar que todo compila y que el flujo PENDING → PROCESSED funciona.

### 1. Entra ID
Sigue `docs/entra-id.md`. Necesitas 3 valores: tenant id, client id de `ventas-api` y client id de `ventas-spa`.

### 2. Infraestructura
```powershell
cd infra
copy terraform.tfvars.example terraform.tfvars   # completa perfil, instance profile y los 3 IDs de Entra
terraform init
terraform apply
terraform output
```
Después agrega `frontend_https_url` como **Redirect URI (SPA)** de `ventas-spa` en Entra ID.

### 3. Imágenes a ECR
```powershell
.\scripts\build-push.ps1 -Profile TU_PERFIL -Region us-east-1 -Tag v1
```

### 4. Desplegar en Swarm (desde el manager, vía SSM)
```powershell
terraform -chdir=infra output -raw ssm_manager_command   # copia y ejecuta
```
```bash
sudo -i
git clone https://github.com/TU_USUARIO/TU_REPO.git app && cd app
./scripts/desplegar-stack.sh /examen-ventas v1          # /<project_tag>
docker stack services examen
docker node ls
```

> **Si tu cuenta no permite CloudFront:** usa `enable_cloudfront = false` y para el login abre el frontend en tu PC
> (`docker run -p 8080:80 -e ENTRA_TENANT_ID=… -e ENTRA_SPA_CLIENT_ID=… -e ENTRA_API_SCOPE=api://…/Ventas.ReadWrite -e API_BASE_URL=<api_url> <registry>/examen/frontend:v1`).
> Entra acepta `http://localhost:8080/` y API Gateway ya permite ese origen. El ALB público sigue sirviendo el frontend.

### 5. Verificar
- Abre `frontend_https_url`, inicia sesión y compra. La venta aparece en *Mis solicitudes* como PENDING y luego PROCESSED; en el *Panel* solo aparecen las PROCESSED.
- Grafana: `terraform output -raw ssm_grafana_port_forward` y luego http://localhost:3000 (usuario `admin`, clave en `/root/grafana-admin-password.txt` del manager).
- Kafka UI: `terraform output -raw ssm_kafka_ui_port_forward` y luego http://localhost:9000.

## Pruebas automatizadas
```bash
mvn -q test       # o se ejecutan dentro de cada docker build
```
| Test | Qué demuestra |
|---|---|
| `VentaValidatorTest` | JSON malformado, campos faltantes, cantidad 0, producto sin precio, eventTime futuro; un evento **tardío es válido** |
| `NegocioTopologyTest` | total y descuento; **eventId duplicado no duplica venta ni monto**; rechazo de negocio; **tardío dentro de gracia entra a la ventana, fuera de gracia queda PROCESSED pero excluido del agregado** |
| `EstadoVentaTest` | tabla de transiciones e idempotencia del CRUD |
| `OutboxPublisherTest` | Kafka caído: la fila no se pierde y se publica en el siguiente intento |
| `UsuarioTest` | `clienteId` = claim `oid`; autorización contextual |

## Cambios sobre la base del laboratorio (`infra/`)
- 6 subnets /25: se agregó la capa **de datos aislada** (route table sin 0.0.0.0/0) y un DB subnet group.
- **Lifecycle hook de lanzamiento**: el worker completa `CONTINUE` solo cuando `docker info` dice `active`, y `ABANDON` si falla.
- RDS PostgreSQL privado (cifrado, backups de 1 día). La clave se genera con `random_password` y se guarda en SSM SecureString; en Swarm se monta como **Docker secret**.
- 2 EC2 Kafka (ZooKeeper en kafka-1) con SG: 9092 solo desde Swarm y entre brokers, 2181 solo entre brokers.
- ALB interno + VPC Link + API Gateway HTTP API con **JWT authorizer** (issuer, audience y scope `Ventas.ReadWrite`) y access logs.
- CloudFront delante del ALB público para tener **HTTPS**, porque Entra ID no acepta redirect URIs http para SPA (salvo localhost).
- ECR para las 5 imágenes y parámetros SSM que consume el script de despliegue.

## Documentación
- [ADR-001: separación validador / negocio](docs/ADR-001-separacion-procesadores.md)
- [Contrato de eventos, estados y topics](docs/contrato-eventos.md)
- [Configuración de Entra ID](docs/entra-id.md)
- [Guion y preguntas de la defensa](docs/defensa.md)
- [Límites conocidos](docs/limites.md)
