# Input variables for VS Recorder infrastructure

variable "aws_region" {
  description = "AWS region to deploy resources"
  type        = string
  default     = "us-east-2"
}

variable "environment" {
  description = "Environment name (e.g., production)"
  type        = string
  default     = "production"
}

variable "project_name" {
  description = "Project name for resource naming"
  type        = string
  default     = "vsrecorder"
}

# VPC Configuration
variable "vpc_cidr" {
  description = "CIDR block for VPC"
  type        = string
  default     = "10.0.0.0/16"
}

variable "public_subnet_cidrs" {
  description = "CIDR blocks for public subnets"
  type        = list(string)
  default     = ["10.0.1.0/24", "10.0.2.0/24"]
}

variable "private_subnet_cidrs" {
  description = "CIDR blocks for private subnets (for RDS)"
  type        = list(string)
  default     = ["10.0.10.0/24", "10.0.11.0/24"]
}

# EC2 Configuration
variable "ec2_instance_type" {
  description = "EC2 instance type"
  type        = string
  default     = "t3.small"
}

variable "ec2_key_name" {
  description = "Name of existing EC2 key pair for SSH access"
  type        = string
}

variable "ec2_private_key_path" {
  description = "Path to the private key file for SSH access (for provisioners)"
  type        = string
  default     = ""
}

variable "allowed_ssh_cidr" {
  description = "CIDR block allowed for SSH access"
  type        = string
  default     = "0.0.0.0/0" # Restrict this to your IP in production
}

variable "engine_worker_security_group_name" {
  description = "Security group of the matchup engine's worker, let in to the job queue on port 6379. Empty: no rule"
  type        = string
  default     = "vsr-engine-worker"
}

# RDS Configuration
variable "db_instance_class" {
  description = "RDS instance class"
  type        = string
  default     = "db.t3.micro"
}

variable "db_name" {
  description = "Name of the production database"
  type        = string
  default     = "vsrecorder"
}

variable "db_name_beta" {
  description = "Name of the beta database"
  type        = string
  default     = "vsrecorder_beta"
}

variable "db_username" {
  description = "Database master username"
  type        = string
  default     = "vsrecorder_admin"
}

variable "db_password" {
  description = "Database master password"
  type        = string
  sensitive   = true
}

# Domain is managed in Cloudflare - manually create A records pointing to EC2 Elastic IP:
# - vsrecorder.app → EC2 Elastic IP
# - api.vsrecorder.app → EC2 Elastic IP
# - beta.vsrecorder.app → EC2 Elastic IP
# - beta-api.vsrecorder.app → EC2 Elastic IP
