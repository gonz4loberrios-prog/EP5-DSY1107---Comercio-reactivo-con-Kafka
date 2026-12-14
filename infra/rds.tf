# PostgreSQL persistente FUERA de Swarm, en subnets de datos aisladas (sin ruta a IGW ni NAT).

resource "random_password" "db" {
  length  = 24
  special = false
}

resource "aws_security_group" "rds" {
  name        = "${var.project_tag}-rds"
  description = "PostgreSQL solo desde los nodos Swarm"
  vpc_id      = module.vpc.vpc_id

  ingress {
    description     = "PostgreSQL desde Swarm (MS CRUD)"
    from_port       = 5432
    to_port         = 5432
    protocol        = "tcp"
    security_groups = [aws_security_group.swarm.id]
  }

  tags = { Name = "${var.project_tag}-rds" }
}

resource "aws_db_instance" "ventas" {
  identifier             = "${var.project_tag}-ventas"
  engine                 = "postgres"
  engine_version         = "16"
  instance_class         = var.db_instance_class
  allocated_storage      = 20
  storage_type           = "gp3"
  storage_encrypted      = true
  db_name                = "ventas"
  username               = "ventas_app"
  password               = random_password.db.result
  db_subnet_group_name   = module.vpc.database_subnet_group_name
  vpc_security_group_ids = [aws_security_group.rds.id]
  publicly_accessible    = false
  multi_az               = false # demo: costo. Producción: Multi-AZ.

  backup_retention_period = 1 # backups automáticos + PITR dentro de la retención
  skip_final_snapshot     = true
  deletion_protection     = false
  apply_immediately       = true

  tags = { Name = "${var.project_tag}-ventas" }
}
