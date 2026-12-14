#!/usr/bin/env bash
# Herramientas Kafka para la defensa. Ejecutar en el MANAGER:  sudo ./scripts/demo/kafka.sh <prefijo-ssm> <comando>
#   topics     -> particiones, RF, líderes e ISR
#   lag        -> offsets y lag de todos los consumer groups
#   dlq        -> muestra la DLQ con headers (payload original + motivo)
#   invalido   -> inyecta un JSON malformado y un evento sin campos en ventas-raw (otro productor)
#   duplicado <ventaId> -> copia el último evento de esa venta en ventas-raw y lo reenvía igual (mismo eventId)
set -euo pipefail
PREFIX="${1:?prefijo}"; CMD="${2:?comando}"
IMDS_TOKEN=$(curl -s -X PUT -H 'X-aws-ec2-metadata-token-ttl-seconds: 300' http://169.254.169.254/latest/api/token)
REGION=$(curl -s -H "X-aws-ec2-metadata-token: $IMDS_TOKEN" http://169.254.169.254/latest/meta-data/placement/region)
get() { aws ssm get-parameter --region "$REGION" --name "$PREFIX/$1" --query Parameter.Value --output text; }
BS="$(get kafka-1),$(get kafka-2)"
K() { docker run --rm -i confluentinc/cp-kafka:7.6.1 "$@"; }

case "$CMD" in
  topics)   K kafka-topics --bootstrap-server "$BS" --describe | grep -E "ventas|ms-procesamiento" ;;
  lag)      K kafka-consumer-groups --bootstrap-server "$BS" --describe --all-groups ;;
  dlq)      K kafka-console-consumer --bootstrap-server "$BS" --topic ventas-raw-dlq --from-beginning \
              --property print.headers=true --property print.key=true --timeout-ms 8000 || true ;;
  invalido)
    printf '%s\n' '{esto no es json' \
      '{"schemaVersion":1,"eventId":"manual-1","ventaId":"no-es-uuid","items":[]}' \
      | K kafka-console-producer --bootstrap-server "$BS" --topic ventas-raw
    echo "Inyectados 2 eventos inválidos. Revisa: $0 $PREFIX dlq" ;;
  duplicado)
    VID="${3:?ventaId}"
    EVT=$(K kafka-console-consumer --bootstrap-server "$BS" --topic ventas-raw --from-beginning --timeout-ms 8000 2>/dev/null | grep "\"ventaId\":\"$VID\"" | tail -1 || true)
    [ -n "$EVT" ] || { echo "No encontré la venta $VID en ventas-raw"; exit 1; }
    echo "$EVT" | K kafka-console-producer --bootstrap-server "$BS" --topic ventas-raw --property parse.key=false
    echo "Reenviado el mismo evento (mismo eventId). ms-procesamiento debe registrar 'Evento duplicado descartado'." ;;
  *) echo "comando desconocido"; exit 1 ;;
esac
