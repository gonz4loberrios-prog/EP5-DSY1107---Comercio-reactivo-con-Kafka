# Construye y sube las 5 imágenes a ECR desde Windows (Docker Desktop + AWS CLI).
# Uso:  .\scripts\build-push.ps1 -Profile mi-perfil -Region us-east-1 -Tag v1
param(
  [Parameter(Mandatory = $true)][string]$Profile,
  [string]$Region = "us-east-1",
  [string]$Tag = "v1",
  [switch]$SkipTests
)
$ErrorActionPreference = "Stop"
$account = aws sts get-caller-identity --query Account --output text --profile $Profile
$registry = "$account.dkr.ecr.$Region.amazonaws.com"
aws ecr get-login-password --region $Region --profile $Profile | docker login --username AWS --password-stdin $registry
$skip = if ($SkipTests) { "true" } else { "false" }
foreach ($svc in @("crud-service", "ms-validador", "ms-procesamiento", "bff", "frontend")) {
  $img = "$registry/examen/${svc}:$Tag"
  Write-Host "== $img" -ForegroundColor Cyan
  docker build --platform linux/amd64 --build-arg SKIP_TESTS=$skip -t $img "./$svc"
  if ($LASTEXITCODE -ne 0) { throw "Falló el build de $svc" }
  docker push $img
  if ($LASTEXITCODE -ne 0) { throw "Falló el push de $svc" }
}
Write-Host "Listo. Registry: $registry  Tag: $Tag" -ForegroundColor Green
