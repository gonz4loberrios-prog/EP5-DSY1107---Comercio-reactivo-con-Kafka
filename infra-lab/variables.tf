variable "aws_profile" {
  type    = string
  default = "default"
}
variable "aws_region" {
  type    = string
  default = "us-east-1"
}
variable "project_tag" {
  type    = string
  default = "examen-lab"
}
variable "vpc_cidr" {
  type    = string
  default = "10.20.0.0/22"
}
variable "instance_profile_name" {
  description = "Instance profile que el lab de AWS Academy permite usar (con SSM)."
  type        = string
  default     = "App-Role"
}
variable "manager_instance_type" {
  type    = string
  default = "t3.small"
}
variable "worker_instance_type" {
  type    = string
  default = "t3.medium"
}
variable "kafka_instance_type" {
  type    = string
  default = "t3.small"
}
