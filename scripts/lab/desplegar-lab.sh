#!/usr/bin/env bash
# Ejecutar EN EL MANAGER como root, con el Swarm ya formado (manager + worker):
#   ./scripts/lab/desplegar-lab.sh <ip-privada-kafka-1> <ip-privada-kafka-2>
set -euo pipefail
K1="${1:?IP privada de kafka-1}"; K2="${2:?IP privada de kafka-2}"
DIR="$(cd "$(dirname "$0")/../.." && pwd)"
REG=127.0.0.1:5000

[ "$(docker info --format '{{.Swarm.ControlAvailable}}')" = "true" ] || { echo "Ejecuta esto en el MANAGER del Swarm"; exit 1; }

echo "== Registry privado del Swarm (reemplaza ECR, no permitido en este lab)"
docker service inspect registry >/dev/null 2>&1 || \
  docker service create --name registry --publish published=5000,target=5000 \
    --constraint node.role==manager --detach=false registry:2

echo "== Construyendo y publicando las 5 imágenes (5-10 min la primera vez)"
for s in crud-service ms-validador ms-procesamiento bff frontend; do
  echo "--- $s"
  docker build -q --build-arg SKIP_TESTS=true -t "$REG/examen/$s:v1" "$DIR/$s"
  docker push -q "$REG/examen/$s:v1"
done

echo "== Docker secrets"
docker secret inspect db_password >/dev/null 2>&1 || openssl rand -hex 16 | tr -d '\n' | docker secret create db_password -
if ! docker secret inspect grafana_admin_password >/dev/null 2>&1; then
  openssl rand -hex 8 | tr -d '\n' > /root/grafana-admin-password.txt
  docker secret create grafana_admin_password /root/grafana-admin-password.txt
fi

echo "== Topics Kafka con RF=2"
docker run --rm -v "$DIR/scripts:/s:ro" confluentinc/cp-kafka:7.6.1 bash /s/crear-topics.sh "$K1:9092,$K2:9092" 2

echo "== Desplegando stack 'examen'"
export REGISTRY=$REG TAG=v1 KAFKA_1="$K1:9092" KAFKA_2="$K2:9092"
cd "$DIR/deploy"
docker stack deploy -c stack-lab.yml examen
sleep 10
docker stack services examen
echo "Listo. Clave admin de Grafana: $(cat /root/grafana-admin-password.txt)"
