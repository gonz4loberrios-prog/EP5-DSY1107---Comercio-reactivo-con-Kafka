package cl.duoc.ventas.bff;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.config.http.SessionCreationPolicy;
import org.springframework.security.oauth2.core.DelegatingOAuth2TokenValidator;
import org.springframework.security.oauth2.core.OAuth2TokenValidator;
import org.springframework.security.oauth2.jwt.*;
import org.springframework.security.web.SecurityFilterChain;
import org.springframework.web.cors.CorsConfiguration;
import org.springframework.web.cors.CorsConfigurationSource;
import org.springframework.web.cors.UrlBasedCorsConfigurationSource;

import java.util.List;

/**
 * Defensa en profundidad: API Gateway ya validó el access token (JWT authorizer), pero el BFF lo vuelve a
 * validar (firma con JWKS de Entra, issuer, audience, exp) y exige el scope. Así, aunque alguien llegara
 * al ALB interno saltándose API Gateway, no obtiene datos sin un access token válido.
 * El ID token NUNCA se acepta: su audience es el client id de la SPA, no el de la API.
 */
@Configuration
public class SecurityConfig {

    @Bean
    @ConditionalOnProperty(name = "seguridad.jwt.habilitada", havingValue = "true", matchIfMissing = true)
    SecurityFilterChain conJwt(HttpSecurity http, JwtDecoder decoder,
                               @Value("${entra.scope}") String scope) throws Exception {
        http.csrf(c -> c.disable())
            .sessionManagement(s -> s.sessionCreationPolicy(SessionCreationPolicy.STATELESS))
            .authorizeHttpRequests(a -> a
                    .requestMatchers("/actuator/health", "/actuator/health/**", "/actuator/prometheus").permitAll()
                    .requestMatchers("/api/**").hasAuthority("SCOPE_" + scope)
                    .anyRequest().denyAll())
            .oauth2ResourceServer(o -> o.jwt(j -> j.decoder(decoder)));
        return http.build();
    }

    @Bean
    @ConditionalOnProperty(name = "seguridad.jwt.habilitada", havingValue = "true", matchIfMissing = true)
    JwtDecoder entraJwtDecoder(@Value("${entra.tenant-id}") String tenant,
                               @Value("${entra.audience}") String audience) {
        NimbusJwtDecoder d = NimbusJwtDecoder
                .withJwkSetUri("https://login.microsoftonline.com/" + tenant + "/discovery/v2.0/keys").build();
        OAuth2TokenValidator<Jwt> issuerYExp =
                JwtValidators.createDefaultWithIssuer("https://login.microsoftonline.com/" + tenant + "/v2.0");
        OAuth2TokenValidator<Jwt> aud = new JwtClaimValidator<List<String>>(JwtClaimNames.AUD,
                a -> a != null && (a.contains(audience) || a.contains("api://" + audience)));
        d.setJwtValidator(new DelegatingOAuth2TokenValidator<>(issuerYExp, aud));
        return d;
    }

    /** Solo para desarrollo local con docker compose (sin Entra ID). Nunca en Swarm. */
    @Bean
    @ConditionalOnProperty(name = "seguridad.jwt.habilitada", havingValue = "false")
    SecurityFilterChain local(HttpSecurity http, CorsConfigurationSource corsConfigurationSource) throws Exception {
        http.csrf(c -> c.disable()).cors(c -> c.configurationSource(corsConfigurationSource))
            .authorizeHttpRequests(a -> a.anyRequest().permitAll());
        return http.build();
    }

    @Bean
    @ConditionalOnProperty(name = "seguridad.jwt.habilitada", havingValue = "false")
    CorsConfigurationSource corsConfigurationSource(@Value("${seguridad.cors-local:http://localhost:8080}") String origen) {
        CorsConfiguration c = new CorsConfiguration();
        c.setAllowedOrigins(List.of(origen));
        c.setAllowedMethods(List.of("GET", "POST", "OPTIONS"));
        c.setAllowedHeaders(List.of("*"));
        UrlBasedCorsConfigurationSource s = new UrlBasedCorsConfigurationSource();
        s.registerCorsConfiguration("/**", c);
        return s;
    }
}
