resource "aws_security_group" "alb" {
  name        = "${var.project_tag}-alb"
  description = "Entrada HTTP al ALB del frontend de demostracion"
  vpc_id      = module.vpc.vpc_id

  ingress {
    description = "HTTP de demostracion"
    from_port   = 80
    to_port     = 80
    protocol    = "tcp"
    cidr_blocks = ["0.0.0.0/0"]
  }

  egress {
    description = "El ALB puede alcanzar sus targets; el SG de Swarm limita el ingreso"
    from_port   = 0
    to_port     = 0
    protocol    = "-1"
    cidr_blocks = ["0.0.0.0/0"]
  }

  tags = { Name = "${var.project_tag}-alb" }
}

resource "aws_security_group" "swarm" {
  name        = "${var.project_tag}-swarm"
  description = "Swarm privado: ALB, plano de control y overlay solo entre nodos"
  vpc_id      = module.vpc.vpc_id

  ingress {
    description     = "Puerto publicado del frontend desde el ALB"
    from_port       = 8080
    to_port         = 8080
    protocol        = "tcp"
    security_groups = [aws_security_group.alb.id]
  }

  ingress {
    description     = "Puerto publicado del BFF solo desde el ALB interno (VPC Link)"
    from_port       = 8081
    to_port         = 8081
    protocol        = "tcp"
    security_groups = [aws_security_group.alb_interno.id]
  }

  ingress {
    description = "Control de Swarm entre nodos"
    from_port   = 2377
    to_port     = 2377
    protocol    = "tcp"
    self        = true
  }

  ingress {
    description = "Descubrimiento de nodos Swarm TCP"
    from_port   = 7946
    to_port     = 7946
    protocol    = "tcp"
    self        = true
  }

  ingress {
    description = "Descubrimiento de nodos Swarm UDP"
    from_port   = 7946
    to_port     = 7946
    protocol    = "udp"
    self        = true
  }

  ingress {
    description = "Overlay VXLAN de Swarm entre nodos"
    from_port   = 4789
    to_port     = 4789
    protocol    = "udp"
    self        = true
  }

  egress {
    description = "Egress privado a traves del NAT para paquetes y pulls"
    from_port   = 0
    to_port     = 0
    protocol    = "-1"
    cidr_blocks = ["0.0.0.0/0"]
  }

  tags = { Name = "${var.project_tag}-swarm" }
}

resource "aws_instance" "swarm_manager" {
  ami                         = data.aws_ami.amazon_linux_2023.id
  instance_type               = var.manager_instance_type
  subnet_id                   = module.vpc.private_subnets[0]
  vpc_security_group_ids      = [aws_security_group.swarm.id]
  iam_instance_profile        = data.aws_iam_instance_profile.lab.name
  associate_public_ip_address = false
  user_data = templatefile("${path.module}/user_data/manager.sh.tftpl", {
    aws_region           = var.aws_region
    ssm_parameter_prefix = local.ssm_parameter_prefix
  })
  user_data_replace_on_change = true

  metadata_options {
    http_endpoint = "enabled"
    http_tokens   = "required"
  }

  root_block_device {
    encrypted             = true
    volume_type           = "gp3"
    volume_size           = 12
    delete_on_termination = true
  }

  tags = { Name = "${var.project_tag}-manager" }

  depends_on = [module.vpc]
}

resource "aws_lb" "frontend" {
  name               = "duoc-examen-swarm-alb"
  internal           = false
  load_balancer_type = "application"
  subnets            = module.vpc.public_subnets
  security_groups    = [aws_security_group.alb.id]

  enable_deletion_protection = false

  tags = { Name = "${var.project_tag}-alb" }
}

resource "aws_lb_target_group" "frontend" {
  name        = "duoc-examen-swarm-web"
  port        = 8080
  protocol    = "HTTP"
  target_type = "instance"
  vpc_id      = module.vpc.vpc_id

  deregistration_delay = 30

  health_check {
    enabled             = true
    protocol            = "HTTP"
    port                = "traffic-port"
    path                = "/"
    matcher             = "200-399"
    interval            = 15
    timeout             = 5
    healthy_threshold   = 2
    unhealthy_threshold = 3
  }

  tags = { Name = "${var.project_tag}-frontend" }
}

resource "aws_lb_listener" "http" {
  load_balancer_arn = aws_lb.frontend.arn
  port              = 80
  protocol          = "HTTP"

  default_action {
    type             = "forward"
    target_group_arn = aws_lb_target_group.frontend.arn
  }
}

locals {
  worker_asg_name         = "${var.project_tag}-workers"
  worker_launch_hook_name = "${var.project_tag}-worker-join"
}

resource "aws_launch_template" "swarm_worker" {
  name_prefix   = "${var.project_tag}-worker-"
  image_id      = data.aws_ami.amazon_linux_2023.id
  instance_type = var.instance_type
  user_data = base64encode(templatefile("${path.module}/user_data/worker.sh.tftpl", {
    aws_region           = var.aws_region
    ssm_parameter_prefix = local.ssm_parameter_prefix
    asg_name             = local.worker_asg_name
    launch_hook_name     = local.worker_launch_hook_name
  }))

  iam_instance_profile {
    name = data.aws_iam_instance_profile.lab.name
  }

  vpc_security_group_ids = [aws_security_group.swarm.id]

  metadata_options {
    http_endpoint = "enabled"
    http_tokens   = "required"
  }

  block_device_mappings {
    device_name = "/dev/xvda"

    ebs {
      encrypted             = true
      volume_type           = "gp3"
      volume_size           = 12
      delete_on_termination = true
    }
  }

  tag_specifications {
    resource_type = "instance"
    tags          = { Name = "${var.project_tag}-worker", Role = "swarm-worker" }
  }

  tag_specifications {
    resource_type = "volume"
    tags          = { Name = "${var.project_tag}-worker-root" }
  }

  tags = { Name = "${var.project_tag}-worker-template" }
}

resource "aws_autoscaling_group" "swarm_workers" {
  name                      = local.worker_asg_name
  min_size                  = var.worker_min_size
  desired_capacity          = var.worker_desired_capacity
  max_size                  = var.worker_max_size
  vpc_zone_identifier       = module.vpc.private_subnets
  target_group_arns         = [aws_lb_target_group.frontend.arn, aws_lb_target_group.bff.arn]
  health_check_type         = "ELB"
  health_check_grace_period = 1800
  wait_for_capacity_timeout = "30m"

  launch_template {
    id      = aws_launch_template.swarm_worker.id
    version = "$Latest"
  }

  # Hook de LANZAMIENTO (requisito de la guía): la instancia queda en Pending:Wait hasta que el
  # bootstrap confirma que el nodo quedó Ready/Active en el Swarm (complete-lifecycle-action CONTINUE).
  # Si el bootstrap falla, el script envía ABANDON explícito: el ASG la termina y no recibe tráfico.
  # default_result solo aplica si el script no logra llamar a la API (p. ej. falta el permiso IAM
  # autoscaling:CompleteLifecycleAction en el rol del laboratorio). Ver variable launch_hook_default_result.
  initial_lifecycle_hook {
    name                 = local.worker_launch_hook_name
    lifecycle_transition = "autoscaling:EC2_INSTANCE_LAUNCHING"
    heartbeat_timeout    = 1200
    default_result       = var.launch_hook_default_result
  }

  tag {
    key                 = "Name"
    value               = "${var.project_tag}-worker"
    propagate_at_launch = true
  }

  tag {
    key                 = "Project"
    value               = var.project_tag
    propagate_at_launch = true
  }

  depends_on = [module.vpc, aws_instance.swarm_manager]
}

resource "aws_autoscaling_policy" "worker_cpu" {
  count                  = var.enable_cpu_target_tracking ? 1 : 0
  name                   = "${var.project_tag}-worker-cpu-target"
  policy_type            = "TargetTrackingScaling"
  autoscaling_group_name = aws_autoscaling_group.swarm_workers.name

  target_tracking_configuration {
    target_value = 50

    predefined_metric_specification {
      predefined_metric_type = "ASGAverageCPUUtilization"
    }
  }
}

resource "aws_autoscaling_lifecycle_hook" "worker_termination" {
  name                   = "${var.project_tag}-worker-drain"
  autoscaling_group_name = aws_autoscaling_group.swarm_workers.name
  lifecycle_transition   = "autoscaling:EC2_INSTANCE_TERMINATING"
  heartbeat_timeout      = 900
  default_result         = "CONTINUE"
}
