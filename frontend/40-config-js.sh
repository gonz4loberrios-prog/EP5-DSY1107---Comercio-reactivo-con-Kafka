#!/bin/sh
# Genera config.js en el arranque desde variables de entorno del servicio Swarm (sin secretos: solo IDs públicos).
cat > /usr/share/nginx/html/config.js <<CFG
window.APP_CONFIG = {
  tenantId: "${ENTRA_TENANT_ID:-}",
  spaClientId: "${ENTRA_SPA_CLIENT_ID:-}",
  apiScope: "${ENTRA_API_SCOPE:-}",
  apiBaseUrl: "${API_BASE_URL:-http://localhost:8081}",
  authEnabled: ${AUTH_ENABLED:-true},
  tiendaId: "${TIENDA_ID:-T-01}"
};
CFG
