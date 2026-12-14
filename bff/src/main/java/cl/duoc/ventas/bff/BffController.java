package cl.duoc.ventas.bff;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ArrayNode;
import com.fasterxml.jackson.databind.node.ObjectNode;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.slf4j.MDC;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.client.RestClient;
import org.springframework.web.client.RestClientResponseException;

import java.math.BigDecimal;
import java.util.Map;

/**
 * Contrato pensado para las vistas (carrito y panel). Orquesta llamadas al CRUD y aplica autorización
 * contextual. NO contiene lógica de procesamiento de ventas (validación/negocio viven en los MS Kafka).
 */
@RestController
@RequestMapping("/api")
public class BffController {
    private static final Logger log = LoggerFactory.getLogger(BffController.class);
    private final RestClient crud;
    private final ObjectMapper om;

    public BffController(RestClient.Builder builder, ObjectMapper om, @Value("${crud.url}") String crudUrl) {
        this.om = om;
        this.crud = builder.baseUrl(crudUrl)
                .requestInterceptor((req, body, exec) -> {
                    String corr = MDC.get("correlationId");
                    if (corr != null) req.getHeaders().set(CorrelationFilter.HEADER, corr);
                    return exec.execute(req, body);
                }).build();
    }

    @GetMapping("/me")
    public Map<String, Object> me(Authentication auth) {
        Usuario u = Usuario.de(auth);
        return Map.of("id", u.id(), "nombre", u.nombre() == null ? "" : u.nombre(), "claims", u.claims());
    }

    @GetMapping("/catalogo")
    public JsonNode catalogo() {
        return crud.get().uri("/api/productos").retrieve().body(JsonNode.class);
    }

    @PostMapping("/ventas")
    public ResponseEntity<JsonNode> comprar(@RequestBody JsonNode carrito, Authentication auth,
                                            @RequestHeader(value = "Idempotency-Key", required = false) String idem) {
        Usuario u = Usuario.de(auth);
        JsonNode venta = crud.post().uri("/api/ventas")
                .header("X-Cliente-Id", u.id())
                .headers(h -> { if (idem != null) h.set("Idempotency-Key", idem); })
                .body(carrito).retrieve().body(JsonNode.class);
        log.info("Checkout aceptado ventaId={} usuario={}", venta.path("id").asText(), u.id());
        return ResponseEntity.status(HttpStatus.ACCEPTED).body(venta);
    }

    @GetMapping("/ventas/{id}")
    public ResponseEntity<JsonNode> estado(@PathVariable String id, Authentication auth) {
        JsonNode v = crud.get().uri("/api/ventas/{id}", id).retrieve().body(JsonNode.class);
        if (!Usuario.de(auth).esDueno(v.path("clienteId").asText())) return ResponseEntity.status(HttpStatus.FORBIDDEN).build();
        return ResponseEntity.ok(v);
    }

    /** Solicitudes del usuario con su estado (PENDING/PROCESSED/REJECTED). Vista separada del historial procesado. */
    @GetMapping("/mis-ventas")
    public JsonNode misVentas(Authentication auth) {
        return crud.get().uri("/api/ventas/cliente/{c}", Usuario.de(auth).id()).retrieve().body(JsonNode.class);
    }

    /** Prueba de duplicado: re-encola el MISMO evento (mismo eventId). Solo el dueño puede hacerlo. */
    @PostMapping("/ventas/{id}/reenviar")
    public ResponseEntity<JsonNode> reenviar(@PathVariable String id, Authentication auth) {
        JsonNode v = crud.get().uri("/api/ventas/{id}", id).retrieve().body(JsonNode.class);
        if (!Usuario.de(auth).esDueno(v.path("clienteId").asText())) return ResponseEntity.status(HttpStatus.FORBIDDEN).build();
        return ResponseEntity.accepted().body(crud.post().uri("/api/ventas/{id}/republicar", id).retrieve().body(JsonNode.class));
    }

    /** Panel: SOLO ventas PROCESSED (el CRUD filtra por estado persistido) + resumen para la vista. */
    @GetMapping("/panel/ventas-procesadas")
    public JsonNode panel() {
        JsonNode lista = crud.get().uri("/api/ventas/procesadas").retrieve().body(JsonNode.class);
        BigDecimal monto = BigDecimal.ZERO;
        ArrayNode ventas = om.createArrayNode();
        for (JsonNode v : lista) {
            ObjectNode n = ventas.addObject();
            for (String c : new String[]{"id", "tiendaId", "status", "subtotal", "descuento", "total", "eventTime", "updatedAt", "correlationId", "items"})
                n.set(c, v.get(c));
            if (v.hasNonNull("total")) monto = monto.add(v.get("total").decimalValue());
        }
        ObjectNode out = om.createObjectNode();
        out.set("ventas", ventas);
        out.putObject("resumen").put("cantidad", ventas.size()).put("montoTotal", monto);
        return out;
    }

    @GetMapping("/panel/agregados")
    public JsonNode agregados() {
        return crud.get().uri("/api/agregados").retrieve().body(JsonNode.class);
    }

    @ExceptionHandler(RestClientResponseException.class)
    public ResponseEntity<String> errorCrud(RestClientResponseException e) {
        return ResponseEntity.status(e.getStatusCode()).body(e.getResponseBodyAsString());
    }
}
