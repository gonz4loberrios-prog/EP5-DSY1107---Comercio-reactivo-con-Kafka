#!/usr/bin/env bash
# Ejecutar EN EL MANAGER (sesión SSM):  sudo ./scripts/desplegar-stack.sh /<project_tag> [tag]
# Lee de SSM Parameter Store todo lo que Terraform publicó; no hay secretos en el repositorio.
set -euo pipefail
PREFIX="${1:?prefijo SSM requerido, ej /examen-ventas}"
export TAG="${2:-v1}"
DIR="$(cd "$(dirname "$0")/.." && pwd)"
IMDS_TOKEN=$(curl -s -X PUT -H 'X-aws-ec2-metadata-token-ttl-seconds: 300' http://169.254.169.254/latest/api/token)
REGION=$(curl -s -H "X-aws-ec2-metadata-token: $IMDS_TOKEN" http://169.254.169.254/latest/meta-data/placement/region)

get() { aws ssm get-parameter --region "$REGION" --name "$PREFIX/$1" ${2:-} --query Parameter.Value --output text; }

export REGISTRY=$(get registry)
export KAFKA_1=$(get kafka-1) KAFKA_2=$(get kafka-2)
export DB_HOST=$(get db-host) DB_USER=$(get db-user)
export ENTRA_TENANT_ID=$(get entra-tenant-id) ENTRA_SPA_CLIENT_ID=$(get entra-spa-client-id)
export ENTRA_API_AUDIENCE=$(get entra-api-audience) ENTRA_API_SCOPE=$(get entra-api-scope)
export API_BASE_URL=$(get api-url)
export AUTH_ENABLED=$(get auth-enabled)

echo "== Login ECR ($REGISTRY)"
aws ecr get-login-password --region "$REGION" | docker login --username AWS --password-stdin "${REGISTRY%%/*}"

echo "== Docker secrets (solo se crean si no existen)"
docker secret inspect db_password >/dev/null 2>&1 || get db-password --with-decryption | tr -d '\n' | docker secret create db_password -
if ! docker secret inspect grafana_admin_password >/dev/null 2>&1; then
  openssl rand -base64 18 | tr -d '\n' > /root/grafana-admin-password.txt
  docker secret create grafana_admin_password /root/grafana-admin-password.txt
  echo "Clave admin de Grafana guardada en /root/grafana-admin-password.txt"
fi

echo "== Topics Kafka (RF=2)"
docker run --rm -v "$DIR/scripts:/s:ro" confluentinc/cp-kafka:7.6.1 bash /s/crear-topics.sh "$KAFKA_1,$KAFKA_2" 2

echo "== Retirando el NGINX de demostración del laboratorio (si existe)"
docker service rm frontend 2>/dev/null || true

echo "== Desplegando stack 'examen'"
cd "$DIR/deploy"
docker stack deploy --with-registry-auth -c stack.yml examen
sleep 5
docker stack services examen
