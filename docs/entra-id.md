# Configurar Microsoft Entra ID (≈10 min, portal https://entra.microsoft.com)

## 1. App `ventas-api` (la API protegida)
1. **App registrations → New registration**. Nombre `ventas-api`, cuentas *solo de este directorio*, sin redirect URI.
2. Copia el **Application (client) ID**. Es `entra_api_client_id` y es la *audience* del access token.
3. **Expose an API → Add** el Application ID URI (`api://<client-id>`). Luego **Add a scope**: `Ventas.ReadWrite` (Admins and users, Enabled).
4. **Manifest**: en `api` / `requestedAccessTokenVersion` (o `accessTokenAcceptedVersion` en el manifiesto antiguo), pon **2** y guarda.
   Así el token trae `iss = https://login.microsoftonline.com/<tenant>/v2.0` y `aud = <client-id>`, que es lo que configuramos en API Gateway y en el BFF.

## 2. App `ventas-spa` (el frontend)
1. **New registration** `ventas-spa`. En *Redirect URI* elige la plataforma **Single-page application (SPA)** y pon `http://localhost:8080/`. Después de `terraform apply` agrega `frontend_https_url` (por ejemplo `https://dxxxx.cloudfront.net/`).
2. Copia su client ID. Es `entra_spa_client_id`.
3. **API permissions → Add → My APIs → ventas-api → Delegated → Ventas.ReadWrite**. Luego **Grant admin consent**, o el usuario lo aceptará al iniciar sesión.
4. No crees *client secret*: una SPA es un cliente público y usa **PKCE**.

## 3. Usuario de prueba
**Users → New user** (por ejemplo `cliente.demo@<tu-dominio>.onmicrosoft.com`).

## 4. Tenant ID
**Overview → Directory (tenant) ID**. Es `entra_tenant_id`.

## Cómo se usan los tokens
- **ID token:** su `aud` es el client id de la SPA y solo sirve para que el frontend sepa quién es el usuario. **No** se envía a la API, y si se envía, API Gateway lo rechaza (el botón de la vista *Identidad* lo demuestra).
- **Access token:** su `aud` es `ventas-api`, trae `scp: Ventas.ReadWrite` y se envía como `Authorization: Bearer`.
- API Gateway valida firma (JWKS), `iss`, `aud`, `exp`/`nbf` y que `scp` contenga `Ventas.ReadWrite`. El BFF repite la validación (defensa en profundidad) y usa `oid` como `clienteId`.
