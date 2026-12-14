#!/usr/bin/env bash
# Crea los topics del pipeline. Uso: crear-topics.sh <bootstrap> <replication-factor>
# En AWS lo ejecuta desplegar-stack.sh desde el manager (el SG de Swarm puede llegar a 9092).
set -euo pipefail
BOOTSTRAP="${1:?bootstrap requerido, ej 10.10.2.10:9092,10.10.3.10:9092}"
RF="${2:-2}"
PARTICIONES="${PARTICIONES:-3}"
DIA=86400000

crear() { # nombre retencion_ms [config extra]
  kafka-topics --bootstrap-server "$BOOTSTRAP" --create --if-not-exists --topic "$1" \
    --partitions "$PARTICIONES" --replication-factor "$RF" \
    --config min.insync.replicas=1 --config retention.ms="$2" ${3:+--config "$3"}
}

# Justificación en docs/topics.md
crear ventas-raw          $((7*DIA))
crear ventas-validadas    $((3*DIA))
crear ventas-procesadas   $((7*DIA))
crear ventas-rechazadas   $((14*DIA))
crear ventas-raw-dlq      $((30*DIA))
crear ventas-agregadas    $((7*DIA)) cleanup.policy=compact,delete

kafka-topics --bootstrap-server "$BOOTSTRAP" --describe | grep -E "^Topic|Leader" | grep ventas || true
