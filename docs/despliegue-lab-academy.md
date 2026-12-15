# Despliegue en el lab de AWS Academy asignado (solo EC2 + SSM)

El lab asignado (ACOv1, Módulo 2 · Lab 1 "Using AWS Systems Manager") **niega** ELB, ECR, RDS, API Gateway (VPC Link) y CloudWatch Logs. La evidencia es el error `AccessDenied` de `terraform apply` sobre `infra/`.

| Requisito | Arquitectura objetivo (`infra/`) | Lo que se pudo desplegar en el lab (`infra-lab/`) |
|---|---|---|
| Red 3 capas × 2 AZ | ✅ | ✅ igual (route tables: pública→IGW, app→NAT, datos→sin ruta) |
| Swarm manager + worker privados, SSM sin SSH | ✅ + ASG con lifecycle hook | ✅ 2 EC2 fijas (Swarm formado a mano según la guía) |
| Kafka 2 EC2, RF=2, ZooKeeper | ✅ | ✅ igual |
| Imágenes | ECR | Registry privado como servicio Swarm (`registry:2`) |
| PostgreSQL | RDS en subnets de datos | Servicio Swarm **fijado al manager** con volumen; justificación: RDS denegado |
| Entrada | CloudFront → ALB → frontend; API GW (JWT) → VPC Link → ALB interno → BFF | Túnel SSM port-forwarding (8080 frontend, 8081 BFF) |
| Auto Scaling worker | ASG + hooks | No permitido; se explica con `infra/compute.tf` |
