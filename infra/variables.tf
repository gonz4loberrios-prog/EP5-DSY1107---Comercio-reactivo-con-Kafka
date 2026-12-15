variable "aws_profile" {
  description = "Perfil local de AWS CLI usado por Terraform."
  type        = string
}

variable "aws_region" {
  description = "Región donde se despliega el laboratorio."
  type        = string
  default     = "us-east-1"
}

variable "project_tag" {
  description = "Tag para identificar y limpiar los recursos del laboratorio."
  type        = string
}

variable "vpc_cidr" {
  description = "CIDR para la VPC del laboratorio."
  type        = string
}

variable "instance_profile_name" {
  description = "Instance profile existente que permite SSM en la cuenta de laboratorio."
  type        = string
}

variable "instance_type" {
  description = "Tipo de instancia de los workers Swarm."
  type        = string
  default     = "t3.medium" # 4 GiB: 4 JVM + Prometheus/Grafana por worker
}

variable "worker_min_size" {
  type    = number
  default = 1
}

variable "worker_desired_capacity" {
  type    = number
  default = 1
}

variable "worker_max_size" {
  type    = number
  default = 2
}

variable "enable_cpu_target_tracking" {
  description = "Crea una política de target tracking CPU para el ASG de workers."
  type        = bool
  default     = true
}

# ---------------- Extensiones para el encargo EP5 ----------------

variable "manager_instance_type" {
  description = "Tipo de EC2 del manager fijo (drenado: no ejecuta tareas)."
  type        = string
  default     = "t3.small"
}

variable "kafka_instance_type" {
  description = "Tipo de EC2 de los dos brokers Kafka."
  type        = string
  default     = "t3.small"
}

variable "db_instance_class" {
  description = "Clase de la instancia RDS PostgreSQL."
  type        = string
  default     = "db.t3.micro"
}

variable "enable_entra_auth" {
  description = "true: API Gateway exige access token de Entra ID (JWT authorizer). false: rutas sin autorizador."
  type        = bool
  default     = true
}

variable "entra_tenant_id" {
  description = "Directory (tenant) ID de Microsoft Entra ID."
  type        = string
  default     = "sin-entra"
}

variable "entra_api_client_id" {
  description = "Application (client) ID de la app registrada 'ventas-api' (audience del access token v2)."
  type        = string
  default     = "sin-entra"
}

variable "entra_spa_client_id" {
  description = "Application (client) ID de la app registrada 'ventas-spa' (frontend, plataforma SPA)."
  type        = string
  default     = "sin-entra"
}

variable "entra_api_scope_name" {
  description = "Nombre del scope expuesto por ventas-api."
  type        = string
  default     = "Ventas.ReadWrite"
}

variable "enable_cloudfront" {
  description = "CloudFront delante del ALB público para tener HTTPS (Entra ID exige https en el redirect URI de una SPA)."
  type        = bool
  default     = true
}

variable "cors_extra_origins" {
  description = "Orígenes adicionales permitidos por API Gateway (pruebas locales)."
  type        = list(string)
  default     = ["http://localhost:8080"]
}

variable "launch_hook_default_result" {
  description = "Resultado del hook de lanzamiento si expira sin respuesta. ABANDON es lo correcto en producción; CONTINUE evita un ciclo de reemplazos si el rol del lab no puede llamar a CompleteLifecycleAction."
  type        = string
  default     = "ABANDON"
  validation {
    condition     = contains(["ABANDON", "CONTINUE"], var.launch_hook_default_result)
    error_message = "Debe ser ABANDON o CONTINUE."
  }
}
