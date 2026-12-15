output "manager_id" { value = aws_instance.swarm_manager.id }
output "worker_id" { value = aws_instance.swarm_worker.id }
output "kafka_1_ip" { value = aws_instance.kafka_1.private_ip }
output "kafka_2_ip" { value = aws_instance.kafka_2.private_ip }
output "kafka_2_id" { value = aws_instance.kafka_2.id }

output "ssm_manager" {
  value = "aws ssm start-session --target ${aws_instance.swarm_manager.id} --region ${var.aws_region}"
}
output "ssm_worker" {
  value = "aws ssm start-session --target ${aws_instance.swarm_worker.id} --region ${var.aws_region}"
}
output "ssm_kafka_2" {
  value = "aws ssm start-session --target ${aws_instance.kafka_2.id} --region ${var.aws_region}"
}
output "tunel_frontend" {
  description = "Deja abierta esta ventana y abre http://localhost:8080"
  value       = "aws ssm start-session --region ${var.aws_region} --target ${aws_instance.swarm_manager.id} --document-name AWS-StartPortForwardingSession --parameters portNumber=8080,localPortNumber=8080"
}
output "tunel_bff" {
  description = "Deja abierta esta ventana (la usa el frontend)"
  value       = "aws ssm start-session --region ${var.aws_region} --target ${aws_instance.swarm_manager.id} --document-name AWS-StartPortForwardingSession --parameters portNumber=8081,localPortNumber=8081"
}
output "tunel_kafka_ui" {
  value = "aws ssm start-session --region ${var.aws_region} --target ${aws_instance.kafka_1.id} --document-name AWS-StartPortForwardingSession --parameters portNumber=8080,localPortNumber=9000"
}
output "tunel_grafana" {
  value = "aws ssm start-session --region ${var.aws_region} --target ${aws_instance.swarm_manager.id} --document-name AWS-StartPortForwardingSession --parameters portNumber=3000,localPortNumber=3000"
}
output "route_tables_cli" {
  value = "aws ec2 describe-route-tables --region ${var.aws_region} --filters Name=vpc-id,Values=${module.vpc.vpc_id} --output table"
}
output "vpc_id" { value = module.vpc.vpc_id }
