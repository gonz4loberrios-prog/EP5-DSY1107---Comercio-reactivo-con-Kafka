# Kafka en DOS EC2 dedicadas y privadas (brokers 1 y 2). ZooKeeper corre en kafka-1 (como en los archivos base
# del laboratorio): es punto único de falla del plano de control de Kafka y se declara como límite.

resource "aws_security_group" "kafka" {
  name        = "${var.project_tag}-kafka"
  description = "Kafka privado: 9092 desde Swarm y entre brokers; 2181 solo entre nodos Kafka"
  vpc_id      = module.vpc.vpc_id

  ingress {
    description     = "Clientes Kafka desde los nodos Swarm"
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
    description = "ZooKeeper solo desde los brokers Kafka"
    from_port   = 2181
    to_port     = 2181
    protocol    = "tcp"
    self        = true
  }

  egress {
    description = "Egress por NAT para paquetes e imagenes"
    from_port   = 0
    to_port     = 0
    protocol    = "-1"
    cidr_blocks = ["0.0.0.0/0"]
  }

  tags = { Name = "${var.project_tag}-kafka" }
}

resource "aws_instance" "kafka_1" {
  ami                         = data.aws_ami.amazon_linux_2023.id
  instance_type               = var.kafka_instance_type
  subnet_id                   = module.vpc.private_subnets[0]
  vpc_security_group_ids      = [aws_security_group.kafka.id]
  iam_instance_profile        = data.aws_iam_instance_profile.lab.name
  associate_public_ip_address = false
  user_data = templatefile("${path.module}/user_data/kafka.sh.tftpl", {
    broker_id    = 1
    run_zk       = true
    zk_host      = ""
  })
  user_data_replace_on_change = true

  metadata_options {
    http_endpoint = "enabled"
    http_tokens   = "required"
  }

  root_block_device {
    encrypted             = true
    volume_type           = "gp3"
    volume_size           = 20
    delete_on_termination = true
  }

  tags = { Name = "${var.project_tag}-kafka-1", Role = "kafka-zookeeper" }

  depends_on = [module.vpc]
}

resource "aws_instance" "kafka_2" {
  ami                         = data.aws_ami.amazon_linux_2023.id
  instance_type               = var.kafka_instance_type
  subnet_id                   = module.vpc.private_subnets[1]
  vpc_security_group_ids      = [aws_security_group.kafka.id]
  iam_instance_profile        = data.aws_iam_instance_profile.lab.name
  associate_public_ip_address = false
  user_data = templatefile("${path.module}/user_data/kafka.sh.tftpl", {
    broker_id    = 2
    run_zk       = false
    zk_host      = aws_instance.kafka_1.private_ip
  })
  user_data_replace_on_change = true

  metadata_options {
    http_endpoint = "enabled"
    http_tokens   = "required"
  }

  root_block_device {
    encrypted             = true
    volume_type           = "gp3"
    volume_size           = 20
    delete_on_termination = true
  }

  tags = { Name = "${var.project_tag}-kafka-2", Role = "kafka" }

  depends_on = [module.vpc]
}
