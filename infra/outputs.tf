output "vpc_id" {
  value = module.vpc.vpc_id
}

output "public_subnet_ids" {
  value = module.vpc.public_subnets
}

output "private_subnet_ids" {
  value = module.vpc.private_subnets
}

output "nat_gateway_public_ip" {
  value = module.vpc.nat_public_ips
}

output "frontend_url" {
  description = "Frontend NGINX de demostración; HTTP únicamente."
  value       = "http://${aws_lb.frontend.dns_name}"
}

output "manager_instance_id" {
  value = aws_instance.swarm_manager.id
}

output "worker_asg_name" {
  value = aws_autoscaling_group.swarm_workers.name
}

output "ssm_manager_command" {
  value = "aws ssm start-session --profile ${var.aws_profile} --target ${aws_instance.swarm_manager.id} --region ${var.aws_region}"
}

output "ssm_parameter_prefix" {
  value = local.ssm_parameter_prefix
}

output "worker_lifecycle_hook_name" {
  value = aws_autoscaling_lifecycle_hook.worker_termination.name
}

output "aws_region" {
  value = var.aws_region
}

# ---------------- Extensiones EP5 ----------------

output "frontend_https_url" {
  description = "URL HTTPS del frontend (CloudFront -> ALB público). Regístrala como Redirect URI SPA en Entra ID (con / final)."
  value       = "${local.frontend_origin}/"
}

output "alb_publico_dns" {
  value = aws_lb.frontend.dns_name
}

output "api_url" {
  description = "Endpoint de API Gateway (rutas /api/*, protegidas con JWT de Entra ID)."
  value       = aws_apigatewayv2_api.ventas.api_endpoint
}

output "alb_interno_dns" {
  value = aws_lb.interno.dns_name
}

output "kafka_bootstrap" {
  value = "${aws_instance.kafka_1.private_ip}:9092,${aws_instance.kafka_2.private_ip}:9092"
}

output "kafka_instance_ids" {
  value = { kafka_1 = aws_instance.kafka_1.id, kafka_2 = aws_instance.kafka_2.id }
}

output "rds_endpoint" {
  value = aws_db_instance.ventas.address
}

output "ecr_registry" {
  value = local.registry
}

output "ssm_kafka_ui_port_forward" {
  description = "Abre Kafka UI en http://localhost:9000"
  value       = "aws ssm start-session --profile ${var.aws_profile} --region ${var.aws_region} --target ${aws_instance.kafka_1.id} --document-name AWS-StartPortForwardingSession --parameters portNumber=8080,localPortNumber=9000"
}

output "ssm_grafana_port_forward" {
  description = "Abre Grafana en http://localhost:3000 (routing mesh de Swarm en el manager)"
  value       = "aws ssm start-session --profile ${var.aws_profile} --region ${var.aws_region} --target ${aws_instance.swarm_manager.id} --document-name AWS-StartPortForwardingSession --parameters portNumber=3000,localPortNumber=3000"
}

output "route_tables_cli" {
  description = "Evidencia de route tables por capa"
  value       = "aws ec2 describe-route-tables --profile ${var.aws_profile} --region ${var.aws_region} --filters Name=vpc-id,Values=${module.vpc.vpc_id} --query 'RouteTables[].{id:RouteTableId,subnets:Associations[].SubnetId,routes:Routes[].[DestinationCidrBlock,GatewayId,NatGatewayId]}'"
}

output "database_subnet_ids" {
  value = module.vpc.database_subnets
}
