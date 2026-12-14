package cl.duoc.ventas.bff;

import org.junit.jupiter.api.Test;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.security.oauth2.server.resource.authentication.JwtAuthenticationToken;

import java.time.Instant;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

class UsuarioTest {
    @Test
    void clienteSeTomaDelClaimOidYSoloVeSusVentas() {
        Jwt jwt = Jwt.withTokenValue("t").header("alg", "RS256")
                .claim("oid", "user-123").claim("name", "Ana").claim("scp", "Ventas.ReadWrite")
                .claim("aud", List.of("api-guid"))
                .issuedAt(Instant.now()).expiresAt(Instant.now().plusSeconds(60)).build();
        Usuario u = Usuario.de(new JwtAuthenticationToken(jwt));
        assertThat(u.id()).isEqualTo("user-123");
        assertThat(u.esDueno("user-123")).isTrue();
        assertThat(u.esDueno("otro")).isFalse();
    }
}
