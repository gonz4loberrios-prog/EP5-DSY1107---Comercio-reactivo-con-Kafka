# Versión reducida para un lab de AWS Academy que SOLO permite VPC + EC2 + SSM
# (sin ELB, ECR, RDS, API Gateway, CloudWatch Logs). La arquitectura completa está en ../infra.

data "aws_availability_zones" "available" { state = "available" }

data "aws_ami" "al2023" {
  most_recent = true
  owners      = ["amazon"]
  filter {
    name   = "name"
    values = ["al2023-ami-2023.*-kernel-6.1-x86_64"]
  }
}

data "aws_iam_instance_profile" "lab" { name = var.instance_profile_name }

locals {
  azs          = slice(data.aws_availability_zones.available.names, 0, 2)
  subnet_cidrs = [for i in range(6) : cidrsubnet(var.vpc_cidr, 3, i)] # 6 x /25: 2 AZ x 3 capas
}

module "vpc" {
  source  = "terraform-aws-modules/vpc/aws"
  version = "6.9.0"

  name = var.project_tag
  cidr = var.vpc_cidr
  azs  = local.azs

  public_subnets   = slice(local.subnet_cidrs, 0, 2)
  private_subnets  = slice(local.subnet_cidrs, 2, 4)
  database_subnets = slice(local.subnet_cidrs, 4, 6)

  create_database_subnet_group           = false # RDS no permitido en este lab
  create_database_subnet_route_table     = true  # route table propia SIN 0.0.0.0/0
  create_database_internet_gateway_route = false
  create_database_nat_gateway_route      = false

  enable_nat_gateway   = true
  single_nat_gateway   = true
  enable_dns_support   = true
  enable_dns_hostnames = true

  public_subnet_tags   = { Tier = "public" }
  private_subnet_tags  = { Tier = "private-app" }
  database_subnet_tags = { Tier = "private-data" }
}

resource "aws_security_group" "swarm" {
  name        = "${var.project_tag}-swarm"
  description = "Swarm privado: plano de control y overlay solo entre nodos; sin entrada desde Internet"
  vpc_id      = module.vpc.vpc_id

  ingress {
    description = "Control Swarm"
    from_port   = 2377
    to_port     = 2377
    protocol    = "tcp"
    self        = true
  }
  ingress {
    description = "Gossip TCP"
    from_port   = 7946
    to_port     = 7946
    protocol    = "tcp"
    self        = true
  }
  ingress {
    description = "Gossip UDP"
    from_port   = 7946
    to_port     = 7946
    protocol    = "udp"
    self        = true
  }
  ingress {
    description = "Overlay VXLAN"
    from_port   = 4789
    to_port     = 4789
    protocol    = "udp"
    self        = true
  }
  ingress {
    description = "Routing mesh / registry entre nodos (puertos publicados)"
    from_port   = 3000
    to_port     = 9090
    protocol    = "tcp"
    self        = true
  }
  egress {
    description = "Salida por NAT (paquetes, imagenes, SSM)"
    from_port   = 0
    to_port     = 0
    protocol    = "-1"
    cidr_blocks = ["0.0.0.0/0"]
  }
  tags = { Name = "${var.project_tag}-swarm" }
}

resource "aws_security_group" "kafka" {
  name        = "${var.project_tag}-kafka"
  description = "Kafka privado: 9092 desde Swarm y entre brokers; 2181 solo entre brokers"
  vpc_id      = module.vpc.vpc_id

  ingress {
    description     = "Clientes Kafka desde Swarm"
    from_port       = 9092
    to_port         = 9092
    protocol        = "tcp"
    security_groups = [aws_security_group.swarm.id]
  }
  ingress {
    description = "Replicacion entre brokers"
    from_port   = 9092
    to_port     = 9092
    protocol    = "tcp"
    self        = true
  }
  ingress {
    description = "ZooKeeper solo entre brokers"
    from_port   = 2181
    to_port     = 2181
    protocol    = "tcp"
    self        = true
  }
  egress {
    from_port   = 0
    to_port     = 0
    protocol    = "-1"
    cidr_blocks = ["0.0.0.0/0"]
  }
  tags = { Name = "${var.project_tag}-kafka" }
}

locals {
  ec2_comun = {
    ami                  = data.aws_ami.al2023.id
    iam_instance_profile = data.aws_iam_instance_profile.lab.name
  }
}

resource "aws_instance" "swarm_manager" {
  ami                         = local.ec2_comun.ami
  instance_type               = var.manager_instance_type
  subnet_id                   = module.vpc.private_subnets[0]
  vpc_security_group_ids      = [aws_security_group.swarm.id]
  iam_instance_profile        = local.ec2_comun.iam_instance_profile
  associate_public_ip_address = false
  user_data                   = templatefile("${path.module}/user_data/swarm.sh.tftpl", { nombre = "swarm-manager-1" })
  metadata_options {
    http_endpoint = "enabled"
    http_tokens   = "required"
  }
  root_block_device {
    encrypted   = true
    volume_type = "gp3"
    volume_size = 30
  }
  tags = { Name = "${var.project_tag}-swarm-manager-1", Role = "swarm-manager" }
}

resource "aws_instance" "swarm_worker" {
  ami                         = local.ec2_comun.ami
  instance_type               = var.worker_instance_type
  subnet_id                   = module.vpc.private_subnets[1]
  vpc_security_group_ids      = [aws_security_group.swarm.id]
  iam_instance_profile        = local.ec2_comun.iam_instance_profile
  associate_public_ip_address = false
  user_data                   = templatefile("${path.module}/user_data/swarm.sh.tftpl", { nombre = "swarm-worker-1" })
  metadata_options {
    http_endpoint = "enabled"
    http_tokens   = "required"
  }
  root_block_device {
    encrypted   = true
    volume_type = "gp3"
    volume_size = 20
  }
  tags = { Name = "${var.project_tag}-swarm-worker-1", Role = "swarm-worker" }
}

resource "aws_instance" "kafka_1" {
  ami                         = local.ec2_comun.ami
  instance_type               = var.kafka_instance_type
  subnet_id                   = module.vpc.private_subnets[0]
  vpc_security_group_ids      = [aws_security_group.kafka.id]
  iam_instance_profile        = local.ec2_comun.iam_instance_profile
  associate_public_ip_address = false
  user_data                   = templatefile("${path.module}/user_data/kafka.sh.tftpl", { broker_id = 1, run_zk = true, zk_host = "" })
  metadata_options {
    http_endpoint = "enabled"
    http_tokens   = "required"
  }
  root_block_device {
    encrypted   = true
    volume_type = "gp3"
    volume_size = 20
  }
  tags = { Name = "${var.project_tag}-kafka-1", Role = "kafka-zookeeper" }
}

resource "aws_instance" "kafka_2" {
  ami                         = local.ec2_comun.ami
  instance_type               = var.kafka_instance_type
  subnet_id                   = module.vpc.private_subnets[1]
  vpc_security_group_ids      = [aws_security_group.kafka.id]
  iam_instance_profile        = local.ec2_comun.iam_instance_profile
  associate_public_ip_address = false
  user_data                   = templatefile("${path.module}/user_data/kafka.sh.tftpl", { broker_id = 2, run_zk = false, zk_host = aws_instance.kafka_1.private_ip })
  metadata_options {
    http_endpoint = "enabled"
    http_tokens   = "required"
  }
  root_block_device {
    encrypted   = true
    volume_type = "gp3"
    volume_size = 20
  }
  tags = { Name = "${var.project_tag}-kafka-2", Role = "kafka" }
}
