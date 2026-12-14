/* SPA sin framework. Login con Microsoft Entra ID usando MSAL (Authorization Code + PKCE).
   Se usa el ACCESS TOKEN (audience = API) para llamar a API Gateway; el ID token solo identifica al usuario. */
const cfg = window.APP_CONFIG;
const $ = (s) => document.querySelector(s);
const clp = (n) => n == null ? "—" : "$" + Number(n).toLocaleString("es-CL");
const fecha = (s) => s ? new Date(s).toLocaleTimeString("es-CL") : "";
let msalApp = null, cuenta = null, catalogo = [];

async function iniciarAuth() {
  if (!cfg.authEnabled) { $("#usuario").textContent = "Modo local (sin Entra ID)"; $("#btn-login").hidden = true; return; }
  msalApp = new msal.PublicClientApplication({
    auth: { clientId: cfg.spaClientId, authority: `https://login.microsoftonline.com/${cfg.tenantId}`,
            redirectUri: window.location.origin + "/" },
    cache: { cacheLocation: "sessionStorage" }
  });
  const r = await msalApp.handleRedirectPromise();
  cuenta = r?.account || msalApp.getAllAccounts()[0] || null;
  pintarSesion();
}

function pintarSesion() {
  $("#usuario").textContent = cuenta ? `${cuenta.name || cuenta.username}` : "Sin sesión";
  $("#btn-login").hidden = !!cuenta; $("#btn-logout").hidden = !cuenta;
}

async function tokens() {
  if (!cfg.authEnabled) return { accessToken: null, idToken: null };
  if (!cuenta) throw new Error("Inicia sesión primero");
  try {
    return await msalApp.acquireTokenSilent({ scopes: [cfg.apiScope], account: cuenta });
  } catch (e) {
    if (e instanceof msal.InteractionRequiredAuthError) { await msalApp.acquireTokenRedirect({ scopes: [cfg.apiScope] }); }
    throw e;
  }
}

async function api(ruta, opciones = {}, tokenOverride) {
  const headers = { "Content-Type": "application/json", ...(opciones.headers || {}) };
  if (tokenOverride !== undefined) { if (tokenOverride) headers.Authorization = "Bearer " + tokenOverride; }
  else if (cfg.authEnabled) headers.Authorization = "Bearer " + (await tokens()).accessToken;
  const res = await fetch(cfg.apiBaseUrl + ruta, { ...opciones, headers });
  const texto = await res.text();
  let cuerpo; try { cuerpo = texto ? JSON.parse(texto) : null; } catch { cuerpo = texto; }
  return { status: res.status, cuerpo, correlationId: res.headers.get("X-Correlation-Id") };
}

// ---------- Carrito ----------
async function cargarCatalogo() {
  const r = await api("/api/catalogo");
  if (r.status !== 200) { $("#resultado-compra").textContent = `Catálogo: HTTP ${r.status}`; return; }
  catalogo = r.cuerpo;
  $("#catalogo tbody").innerHTML = catalogo.map(p => `<tr><td>${p.nombre} <small>(${p.id})</small></td>
     <td>${clp(p.precio)}</td><td><input type="number" min="0" value="0" data-id="${p.id}"></td></tr>`).join("");
  document.querySelectorAll("#catalogo input").forEach(i => i.addEventListener("input", estimar));
}

function itemsDelCarrito() {
  return [...document.querySelectorAll("#catalogo input")]
    .map(i => ({ productoId: i.dataset.id, cantidad: parseInt(i.value || "0", 10) }))
    .filter(i => i.cantidad !== 0);
}

function estimar() {
  const total = itemsDelCarrito().reduce((s, i) => s + i.cantidad * (catalogo.find(p => p.id === i.productoId)?.precio || 0), 0);
  $("#estimado").textContent = clp(total);
}

async function comprar(items, eventTime, etiqueta) {
  if (!items.length) { $("#resultado-compra").textContent = "Agrega al menos un producto"; return; }
  const body = { tiendaId: $("#tienda").value || cfg.tiendaId, items };
  if (eventTime) body.eventTime = eventTime;
  const r = await api("/api/ventas", { method: "POST", body: JSON.stringify(body), headers: { "Idempotency-Key": crypto.randomUUID() } });
  $("#resultado-compra").textContent = `${etiqueta} → HTTP ${r.status} (correlationId ${r.correlationId})\n` + JSON.stringify(r.cuerpo, null, 2);
}

// ---------- Solicitudes ----------
async function cargarSolicitudes() {
  const r = await api("/api/mis-ventas");
  if (r.status !== 200) return;
  $("#solicitudes tbody").innerHTML = r.cuerpo.map(v => `<tr><td>${fecha(v.createdAt)}</td><td><code>${v.id.slice(0, 8)}</code></td>
    <td><span class="estado ${v.status}">${v.status}</span></td><td>${clp(v.total)}</td>
    <td>${v.motivoRechazo ? v.etapaRechazo + ": " + v.motivoRechazo : ""}</td>
    <td><button data-reenviar="${v.id}" title="Re-encola el mismo eventId">Reenviar evento</button></td></tr>`).join("");
  document.querySelectorAll("[data-reenviar]").forEach(b => b.onclick = async () => {
    const x = await api(`/api/ventas/${b.dataset.reenviar}/reenviar`, { method: "POST" });
    alertaSuave(`Reenvío del mismo eventId → HTTP ${x.status}. El panel no debe duplicar la venta ni el monto.`);
  });
}

// ---------- Panel ----------
async function cargarPanel() {
  const r = await api("/api/panel/ventas-procesadas");
  if (r.status === 200) {
    $("#p-cantidad").textContent = r.cuerpo.resumen.cantidad;
    $("#p-monto").textContent = clp(r.cuerpo.resumen.montoTotal);
    $("#panel tbody").innerHTML = r.cuerpo.ventas.map(v => `<tr><td>${fecha(v.updatedAt)}</td><td><code>${v.id.slice(0, 8)}</code></td>
      <td>${v.tiendaId}</td><td>${clp(v.subtotal)}</td><td>${clp(v.descuento)}</td><td><strong>${clp(v.total)}</strong></td></tr>`).join("");
  }
  const a = await api("/api/panel/agregados");
  if (a.status === 200) $("#agregados tbody").innerHTML = a.cuerpo.map(g => `<tr><td>${g.tiendaId}</td>
      <td>${fecha(g.windowStart)} – ${fecha(g.windowEnd)}</td><td>${g.cantidadVentas}</td><td>${clp(g.montoTotal)}</td></tr>`).join("");
}

// ---------- Identidad ----------
function decodificar(jwt) {
  try { return JSON.parse(atob(jwt.split(".")[1].replace(/-/g, "+").replace(/_/g, "/"))); } catch { return null; }
}
async function probarIdentidad(tipo) {
  const out = $("#identidad");
  try {
    if (tipo === "me") {
      const t = await tokens();
      const c = decodificar(t.accessToken) || {};
      const r = await api("/api/me");
      out.textContent = `Access token (claims, token no mostrado):\n` +
        JSON.stringify({ aud: c.aud, iss: c.iss, scp: c.scp, exp: c.exp && new Date(c.exp * 1000).toISOString(), ver: c.ver }, null, 2) +
        `\n\nGET /api/me → HTTP ${r.status}\n` + JSON.stringify(r.cuerpo, null, 2);
    } else if (tipo === "sin") {
      const r = await api("/api/me", {}, null);
      out.textContent = `Sin Authorization → HTTP ${r.status} (esperado 401)\n${JSON.stringify(r.cuerpo)}`;
    } else if (tipo === "malo") {
      const t = (await tokens()).accessToken;
      const alterado = t.slice(0, -4) + (t.slice(-4) === "AAAA" ? "BBBB" : "AAAA");
      const r = await api("/api/me", {}, alterado);
      out.textContent = `Firma alterada → HTTP ${r.status} (esperado 401)\n${JSON.stringify(r.cuerpo)}`;
    } else if (tipo === "id") {
      const t = await tokens();
      const c = decodificar(t.idToken) || {};
      const r = await api("/api/me", {}, t.idToken);
      out.textContent = `ID token (aud=${c.aud}, es el client id de la SPA, no de la API) → HTTP ${r.status} (esperado 401)`;
    }
  } catch (e) { out.textContent = "Error: " + e.message; }
}

function alertaSuave(msg) { $("#resultado-compra").textContent = msg; const t = $("[data-vista=solicitudes]"); t.textContent = "Mis solicitudes •"; setTimeout(() => t.textContent = "Mis solicitudes", 2000); }

// ---------- Navegación y eventos ----------
let refresco = null;
function mostrar(vista) {
  document.querySelectorAll(".vista").forEach(v => v.hidden = v.id !== "vista-" + vista);
  document.querySelectorAll(".tab").forEach(t => t.classList.toggle("activa", t.dataset.vista === vista));
  clearInterval(refresco);
  const cargar = { solicitudes: cargarSolicitudes, panel: cargarPanel }[vista];
  if (cargar) { cargar(); refresco = setInterval(cargar, 3000); }
}
document.querySelectorAll(".tab").forEach(t => t.onclick = () => mostrar(t.dataset.vista));
$("#btn-login").onclick = () => msalApp.loginRedirect({ scopes: ["openid", "profile", cfg.apiScope] });
$("#btn-logout").onclick = () => msalApp.logoutRedirect({ account: cuenta });
$("#btn-comprar").onclick = () => comprar(itemsDelCarrito(), null, "Compra normal");
$("#btn-invalida").onclick = () => comprar([{ productoId: "P-001", cantidad: 0 }], null, "Venta inválida");
$("#btn-desconocido").onclick = () => comprar([{ productoId: "NO-EXISTE", cantidad: 1 }], null, "Producto desconocido");
$("#btn-tardia-gracia").onclick = () => comprar([{ productoId: "P-003", cantidad: 1 }], new Date(Date.now() - 20000).toISOString(), "Tardía dentro de gracia");
$("#btn-tardia").onclick = () => comprar([{ productoId: "P-005", cantidad: 1 }], new Date(Date.now() - 600000).toISOString(), "Tardía fuera de gracia");
$("#btn-limite").onclick = () => comprar([{ productoId: "P-004", cantidad: 20 }], null, "Sobre límite de negocio");
$("#btn-me").onclick = () => probarIdentidad("me");
$("#btn-sin-token").onclick = () => probarIdentidad("sin");
$("#btn-token-malo").onclick = () => probarIdentidad("malo");
$("#btn-id-token").onclick = () => probarIdentidad("id");
$("#tienda").value = cfg.tiendaId;

iniciarAuth().then(() => { if (!cfg.authEnabled || cuenta) cargarCatalogo(); })
  .catch(e => $("#resultado-compra").textContent = "Error de autenticación: " + e.message);
