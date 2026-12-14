#!/usr/bin/env bash
# Uso: ./scripts/build-push.sh <aws-profile> [region] [tag]
set -euo pipefail
PROFILE="${1:?perfil}"; REGION="${2:-us-east-1}"; TAG="${3:-v1}"
ACCOUNT=$(aws sts get-caller-identity --query Account --output text --profile "$PROFILE")
REGISTRY="$ACCOUNT.dkr.ecr.$REGION.amazonaws.com"
aws ecr get-login-password --region "$REGION" --profile "$PROFILE" | docker login --username AWS --password-stdin "$REGISTRY"
for svc in crud-service ms-validador ms-procesamiento bff frontend; do
  docker build --platform linux/amd64 -t "$REGISTRY/examen/$svc:$TAG" "./$svc"
  docker push "$REGISTRY/examen/$svc:$TAG"
done
