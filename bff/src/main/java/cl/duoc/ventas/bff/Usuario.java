package cl.duoc.ventas.bff;

import org.springframework.security.core.Authentication;
import org.springframework.security.oauth2.server.resource.authentication.JwtAuthenticationToken;

import java.util.LinkedHashMap;
import java.util.Map;

/** Identidad derivada del access token. clienteId = claim "oid" (id estable del usuario en Entra ID). */
public record Usuario(String id, String nombre, Map<String, Object> claims) {

    public static Usuario de(Authentication auth) {
        if (auth instanceof JwtAuthenticationToken jwt) {
            var t = jwt.getToken();
            String id = t.getClaimAsString("oid") != null ? t.getClaimAsString("oid") : t.getSubject();
            String nombre = t.getClaimAsString("name") != null ? t.getClaimAsString("name") : t.getClaimAsString("preferred_username");
            Map<String, Object> visibles = new LinkedHashMap<>();
            for (String c : new String[]{"iss", "aud", "scp", "oid", "name", "preferred_username", "exp", "iat", "ver"}) {
                if (t.getClaims().containsKey(c)) visibles.put(c, t.getClaims().get(c));
            }
            return new Usuario(id, nombre, visibles);
        }
        return new Usuario("usuario-local", "Usuario local (sin Entra ID)", Map.of());
    }

    /** Autorización contextual: un usuario solo ve/reenvía SUS ventas. */
    public boolean esDueno(String clienteIdVenta) { return id != null && id.equals(clienteIdVenta); }
}
