data "aws_availability_zones" "available" {
  state = "available"
}

data "aws_ami" "amazon_linux_2023" {
  most_recent = true
  owners      = ["amazon"]

  filter {
    name   = "name"
    values = ["al2023-ami-2023.*-kernel-6.1-x86_64"]
  }

  filter {
    name   = "architecture"
    values = ["x86_64"]
  }

  filter {
    name   = "state"
    values = ["available"]
  }
}

data "aws_iam_instance_profile" "lab" {
  name = var.instance_profile_name
}

locals {
  azs = slice(data.aws_availability_zones.available.names, 0, 2)

  # Seis bloques iguales: 2 AZ x 3 capas (pública, privada de aplicación, privada de datos).
  # Con una VPC /22, ceil(log(6,2)) = 3 bits adicionales crean bloques /25 (128 direcciones, 123 utilizables).
  subnet_count   = 6
  subnet_newbits = ceil(log(local.subnet_count, 2))
  subnet_cidrs   = [for netnum in range(local.subnet_count) : cidrsubnet(var.vpc_cidr, local.subnet_newbits, netnum)]

  public_subnets   = slice(local.subnet_cidrs, 0, 2)
  private_subnets  = slice(local.subnet_cidrs, 2, 4)
  database_subnets = slice(local.subnet_cidrs, 4, 6)

  ssm_parameter_prefix = "/${var.project_tag}"

  common_tags = {
    Project = var.project_tag
  }
}

module "vpc" {
  source  = "terraform-aws-modules/vpc/aws"
  version = "6.9.0"

  name = var.project_tag
  cidr = var.vpc_cidr

  azs             = local.azs
  public_subnets   = local.public_subnets
  private_subnets  = local.private_subnets
  database_subnets = local.database_subnets

  # Subnets de datos AISLADAS: route table propia sin 0.0.0.0/0 (ni IGW ni NAT).
  create_database_subnet_group           = true
  create_database_subnet_route_table     = true
  create_database_internet_gateway_route = false
  create_database_nat_gateway_route      = false

  create_igw              = true
  enable_nat_gateway      = true
  single_nat_gateway      = true
  one_nat_gateway_per_az  = false
  map_public_ip_on_launch = true

  enable_dns_support   = true
  enable_dns_hostnames = true

  public_subnet_tags = {
    Tier = "public"
  }

  private_subnet_tags = {
    Tier = "private-app"
  }

  database_subnet_tags = {
    Tier = "private-data"
  }

  tags = local.common_tags
}
