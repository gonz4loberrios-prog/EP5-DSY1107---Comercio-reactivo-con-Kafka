package cl.duoc.ventas.crud.web;

import cl.duoc.ventas.crud.repo.AgregadoRepository;
import cl.duoc.ventas.crud.repo.ProductoRepository;
import cl.duoc.ventas.crud.service.VentaService;
import cl.duoc.ventas.crud.web.Dtos.*;
import cl.duoc.ventas.crud.domain.Producto;
import com.fasterxml.jackson.databind.ObjectMapper;
import jakarta.validation.Valid;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

import java.util.List;
import java.util.NoSuchElementException;
import java.util.UUID;

/** API interna (solo accesible desde la overlay de Swarm; sin puerto publicado). */
@RestController
@RequestMapping("/api")
public class VentaController {
    private final VentaService service;
    private final ProductoRepository productos;
    private final AgregadoRepository agregados;
    private final ObjectMapper om;

    public VentaController(VentaService service, ProductoRepository productos, AgregadoRepository agregados, ObjectMapper om) {
        this.service = service; this.productos = productos; this.agregados = agregados; this.om = om;
    }

    @GetMapping("/productos")
    public List<Producto> productos() { return productos.findAll(); }

    @PostMapping("/ventas")
    public ResponseEntity<VentaResponse> crear(@Valid @RequestBody CrearVentaRequest req,
                                               @RequestHeader("X-Cliente-Id") String clienteId,
                                               @RequestHeader(value = "Idempotency-Key", required = false) String idemKey,
                                               @RequestHeader(value = "X-Correlation-Id", required = false) String corr) {
        var venta = service.crear(req, clienteId, idemKey, corr);
        return ResponseEntity.status(HttpStatus.ACCEPTED).body(VentaResponse.de(venta, om));
    }

    @GetMapping("/ventas/procesadas")
    public List<VentaResponse> procesadas() {
        return service.procesadas().stream().map(v -> VentaResponse.de(v, om)).toList();
    }

    @GetMapping("/ventas/cliente/{clienteId}")
    public List<VentaResponse> deCliente(@PathVariable String clienteId) {
        return service.deCliente(clienteId).stream().map(v -> VentaResponse.de(v, om)).toList();
    }

    @GetMapping("/ventas/{id}")
    public ResponseEntity<VentaResponse> buscar(@PathVariable UUID id) {
        return service.buscar(id).map(v -> ResponseEntity.ok(VentaResponse.de(v, om)))
                .orElse(ResponseEntity.notFound().build());
    }

    @PostMapping("/ventas/{id}/republicar")
    public ResponseEntity<VentaResponse> republicar(@PathVariable UUID id) {
        return ResponseEntity.accepted().body(VentaResponse.de(service.republicar(id), om));
    }

    @GetMapping("/agregados")
    public List<AgregadoResponse> agregados() {
        return agregados.findTop100ByOrderByWindowStartDesc().stream().map(AgregadoResponse::de).toList();
    }

    @ExceptionHandler(NoSuchElementException.class)
    public ResponseEntity<Void> noEncontrado() { return ResponseEntity.notFound().build(); }
}
