data "aws_caller_identity" "current" {}

locals {
  servicios = toset(["frontend", "bff", "crud-service", "ms-validador", "ms-procesamiento"])
  registry  = "${data.aws_caller_identity.current.account_id}.dkr.ecr.${var.aws_region}.amazonaws.com"
}

resource "aws_ecr_repository" "svc" {
  for_each             = local.servicios
  name                 = "examen/${each.key}"
  force_delete         = true
  image_tag_mutability = "MUTABLE"

  image_scanning_configuration {
    scan_on_push = true
  }
}

# Parámetros que consume scripts/desplegar-stack.sh en el manager. La clave de BD es SecureString.
locals {
  parametros = {
    "registry"            = local.registry
    "kafka-1"             = "${aws_instance.kafka_1.private_ip}:9092"
    "kafka-2"             = "${aws_instance.kafka_2.private_ip}:9092"
    "db-host"             = aws_db_instance.ventas.address
    "db-user"             = aws_db_instance.ventas.username
    "entra-tenant-id"     = var.entra_tenant_id
    "entra-spa-client-id" = var.entra_spa_client_id
    "entra-api-audience"  = var.entra_api_client_id
    "entra-api-scope"     = "api://${var.entra_api_client_id}/${var.entra_api_scope_name}"
    "api-url"             = aws_apigatewayv2_api.ventas.api_endpoint
    "frontend-url"        = local.frontend_origin
    "auth-enabled"        = var.enable_entra_auth ? "true" : "false"
  }
}

resource "aws_ssm_parameter" "config" {
  for_each = local.parametros
  name     = "${local.ssm_parameter_prefix}/${each.key}"
  type     = "String"
  value    = each.value
}

resource "aws_ssm_parameter" "db_password" {
  name  = "${local.ssm_parameter_prefix}/db-password"
  type  = "SecureString"
  value = random_password.db.result
}
