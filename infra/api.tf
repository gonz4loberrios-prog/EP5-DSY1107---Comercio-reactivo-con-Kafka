# Navegador -> API Gateway HTTP API (JWT authorizer Entra ID) -> VPC Link -> ALB interno -> BFF (Swarm :8081)

resource "aws_security_group" "vpc_link" {
  name        = "${var.project_tag}-vpclink"
  description = "ENIs del VPC Link de API Gateway"
  vpc_id      = module.vpc.vpc_id

  egress {
    description = "Hacia el ALB interno"
    from_port   = 80
    to_port     = 80
    protocol    = "tcp"
    cidr_blocks = [var.vpc_cidr]
  }

  tags = { Name = "${var.project_tag}-vpclink" }
}

resource "aws_security_group" "alb_interno" {
  name        = "${var.project_tag}-alb-interno"
  description = "ALB interno: solo acepta trafico del VPC Link"
  vpc_id      = module.vpc.vpc_id

  ingress {
    description     = "HTTP desde el VPC Link"
    from_port       = 80
    to_port         = 80
    protocol        = "tcp"
    security_groups = [aws_security_group.vpc_link.id]
  }

  egress {
    description = "Hacia los targets Swarm (el SG de Swarm restringe a 8081)"
    from_port   = 0
    to_port     = 0
    protocol    = "-1"
    cidr_blocks = [var.vpc_cidr]
  }

  tags = { Name = "${var.project_tag}-alb-interno" }
}

resource "aws_lb" "interno" {
  name               = "${substr(var.project_tag, 0, 20)}-bff-int"
  internal           = true
  load_balancer_type = "application"
  subnets            = module.vpc.private_subnets
  security_groups    = [aws_security_group.alb_interno.id]
  tags               = { Name = "${var.project_tag}-alb-interno" }
}

resource "aws_lb_target_group" "bff" {
  name                 = "${substr(var.project_tag, 0, 20)}-bff"
  port                 = 8081
  protocol             = "HTTP"
  target_type          = "instance"
  vpc_id               = module.vpc.vpc_id
  deregistration_delay = 30

  health_check {
    path                = "/actuator/health"
    port                = "traffic-port"
    matcher             = "200"
    interval            = 15
    timeout             = 5
    healthy_threshold   = 2
    unhealthy_threshold = 3
  }
}

resource "aws_lb_listener" "interno" {
  load_balancer_arn = aws_lb.interno.arn
  port              = 80
  protocol          = "HTTP"

  default_action {
    type             = "forward"
    target_group_arn = aws_lb_target_group.bff.arn
  }
}

resource "aws_apigatewayv2_vpc_link" "bff" {
  name               = "${var.project_tag}-vpclink"
  subnet_ids         = module.vpc.private_subnets
  security_group_ids = [aws_security_group.vpc_link.id]
}

locals {
  frontend_origin = var.enable_cloudfront ? "https://${aws_cloudfront_distribution.frontend[0].domain_name}" : "http://${aws_lb.frontend.dns_name}"
}

resource "aws_apigatewayv2_api" "ventas" {
  name          = "${var.project_tag}-api"
  protocol_type = "HTTP"

  # El preflight OPTIONS lo responde API Gateway sin pasar por el authorizer.
  cors_configuration {
    allow_origins  = concat([local.frontend_origin, "http://${aws_lb.frontend.dns_name}"], var.cors_extra_origins)
    allow_methods  = ["GET", "POST", "OPTIONS"]
    allow_headers  = ["authorization", "content-type", "idempotency-key", "x-correlation-id"]
    expose_headers = ["x-correlation-id"]
    max_age        = 300
  }
}

resource "aws_apigatewayv2_authorizer" "entra" {
  count = var.enable_entra_auth ? 1 : 0
  api_id           = aws_apigatewayv2_api.ventas.id
  name             = "entra-id-jwt"
  authorizer_type  = "JWT"
  identity_sources = ["$request.header.Authorization"]

  # Access token v2 de Entra: iss = .../{tenant}/v2.0 ; aud = client id de ventas-api ; scp = Ventas.ReadWrite
  jwt_configuration {
    issuer   = "https://login.microsoftonline.com/${var.entra_tenant_id}/v2.0"
    audience = [var.entra_api_client_id, "api://${var.entra_api_client_id}"]
  }
}

resource "aws_apigatewayv2_integration" "bff" {
  api_id                 = aws_apigatewayv2_api.ventas.id
  integration_type       = "HTTP_PROXY"
  integration_method     = "ANY"
  integration_uri        = aws_lb_listener.interno.arn
  connection_type        = "VPC_LINK"
  connection_id          = aws_apigatewayv2_vpc_link.bff.id
  payload_format_version = "1.0"

  request_parameters = {
    "overwrite:header.X-Request-Id" = "$context.requestId"
  }
}

resource "aws_apigatewayv2_route" "api" {
  api_id               = aws_apigatewayv2_api.ventas.id
  route_key            = "ANY /api/{proxy+}"
  target               = "integrations/${aws_apigatewayv2_integration.bff.id}"
  authorization_type   = var.enable_entra_auth ? "JWT" : "NONE"
  authorizer_id        = var.enable_entra_auth ? aws_apigatewayv2_authorizer.entra[0].id : null
  authorization_scopes = var.enable_entra_auth ? [var.entra_api_scope_name] : null
}

resource "aws_cloudwatch_log_group" "api" {
  name              = "/apigw/${var.project_tag}"
  retention_in_days = 7
}

resource "aws_apigatewayv2_stage" "default" {
  api_id      = aws_apigatewayv2_api.ventas.id
  name        = "$default"
  auto_deploy = true

  access_log_settings {
    destination_arn = aws_cloudwatch_log_group.api.arn
    format = jsonencode({
      requestId   = "$context.requestId"
      routeKey    = "$context.routeKey"
      status      = "$context.status"
      authError   = "$context.authorizer.error"
      sub         = "$context.authorizer.claims.oid"
      latencyMs   = "$context.responseLatency"
      integration = "$context.integrationStatus"
    })
  }
}
