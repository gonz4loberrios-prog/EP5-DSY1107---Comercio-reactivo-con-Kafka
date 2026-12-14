package cl.duoc.ventas.crud.service;

import cl.duoc.ventas.crud.domain.*;
import cl.duoc.ventas.crud.repo.*;
import cl.duoc.ventas.crud.web.Dtos.CrearVentaRequest;
import cl.duoc.ventas.crud.web.Dtos.ItemRequest;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ArrayNode;
import com.fasterxml.jackson.databind.node.ObjectNode;
import io.micrometer.core.instrument.MeterRegistry;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.*;
import java.util.function.Function;
import java.util.stream.Collectors;

@Service
public class VentaService {
    private static final Logger log = LoggerFactory.getLogger(VentaService.class);
    public static final int SCHEMA_VERSION = 1;

    private final VentaRepository ventas;
    private final ProductoRepository productos;
    private final OutboxRepository outbox;
    private final ObjectMapper om;
    private final MeterRegistry metrics;
    private final String topicRaw;

    public VentaService(VentaRepository ventas, ProductoRepository productos, OutboxRepository outbox,
                        ObjectMapper om, MeterRegistry metrics,
                        @Value("${ventas.topics.raw:ventas-raw}") String topicRaw) {
        this.ventas = ventas; this.productos = productos; this.outbox = outbox;
        this.om = om; this.metrics = metrics; this.topicRaw = topicRaw;
    }

    /**
     * Venta PENDING + evento Outbox en UNA transacción PostgreSQL.
     * Si Kafka está caído, la venta igual queda registrada y el OutboxPublisher reintenta después:
     * no existe la "doble escritura" DB/Kafka que podría perder el evento.
     * Idempotencia HTTP: el mismo Idempotency-Key (eventId) devuelve la venta existente.
     */
    @Transactional
    public Venta crear(CrearVentaRequest req, String clienteId, String idempotencyKey, String correlationId) {
        String eventId = (idempotencyKey == null || idempotencyKey.isBlank()) ? UUID.randomUUID().toString() : idempotencyKey;
        Optional<Venta> existente = ventas.findByEventId(eventId);
        if (existente.isPresent()) {
            log.info("Idempotency-Key repetida, se devuelve venta existente eventId={} ventaId={}", eventId, existente.get().getId());
            metrics.counter("crud.ventas.idempotentes").increment();
            return existente.get();
        }
        String corr = (correlationId == null || correlationId.isBlank()) ? UUID.randomUUID().toString() : correlationId;
        Instant eventTime = req.eventTime() != null ? req.eventTime() : Instant.now();

        // El precio sale del catálogo (no se confía en el navegador). Producto desconocido => precio null => lo rechaza el validador.
        Map<String, Producto> catalogo = productos.findAllById(
                        req.items().stream().map(ItemRequest::productoId).collect(Collectors.toSet()))
                .stream().collect(Collectors.toMap(Producto::getId, Function.identity()));
        ArrayNode items = om.createArrayNode();
        for (ItemRequest it : req.items()) {
            ObjectNode n = items.addObject();
            n.put("productoId", it.productoId());
            n.put("cantidad", it.cantidad());
            Producto p = catalogo.get(it.productoId());
            if (p != null) n.put("precioUnitario", p.getPrecio()); else n.putNull("precioUnitario");
        }

        Venta venta = ventas.save(Venta.pendiente(eventId, corr, clienteId, req.tiendaId(), items.toString(), eventTime));
        outbox.save(new OutboxEvent(venta.getId(), topicRaw, venta.getId().toString(), corr, eventoRaw(venta, items)));
        metrics.counter("crud.ventas.creadas").increment();
        log.info("Venta PENDING creada ventaId={} eventId={} correlationId={}", venta.getId(), eventId, corr);
        return venta;
    }

    /**
     * Simula el caso "el publicador envió a Kafka pero se cayó antes de marcar la fila":
     * vuelve a encolar EXACTAMENTE el mismo evento (mismo eventId). ms-procesamiento debe descartarlo.
     */
    @Transactional
    public Venta republicar(UUID ventaId) {
        Venta v = ventas.findById(ventaId).orElseThrow(() -> new NoSuchElementException("venta no existe"));
        try {
            outbox.save(new OutboxEvent(v.getId(), topicRaw, v.getId().toString(), v.getCorrelationId(),
                    eventoRaw(v, (ArrayNode) om.readTree(v.getItemsJson()))));
        } catch (Exception e) {
            throw new IllegalStateException(e);
        }
        metrics.counter("crud.ventas.republicadas").increment();
        log.warn("Evento re-encolado (prueba de duplicado) ventaId={} eventId={}", v.getId(), v.getEventId());
        return v;
    }

    String eventoRaw(Venta v, ArrayNode items) {
        ObjectNode e = om.createObjectNode();
        e.put("schemaVersion", SCHEMA_VERSION);
        e.put("eventType", "VentaSolicitada");
        e.put("eventId", v.getEventId());
        e.put("ventaId", v.getId().toString());
        e.put("correlationId", v.getCorrelationId());
        e.put("clienteId", v.getClienteId());
        e.put("tiendaId", v.getTiendaId());
        e.put("eventTime", v.getEventTime().toString());
        e.set("items", items);
        return e.toString();
    }

    @Transactional
    public void aplicarProcesada(UUID ventaId, BigDecimal subtotal, BigDecimal descuento, BigDecimal total) {
        ventas.findById(ventaId).ifPresentOrElse(v -> {
            if (v.marcarProcesada(subtotal, descuento, total)) {
                metrics.counter("crud.ventas.estado", "status", "PROCESSED").increment();
                // Latencia extremo a extremo: desde que se aceptó el carrito hasta que quedó PROCESSED.
                metrics.timer("crud.ventas.latencia_pipeline").record(java.time.Duration.between(v.getCreatedAt(), Instant.now()));
                log.info("Venta PROCESSED ventaId={} correlationId={} total={}", ventaId, v.getCorrelationId(), total);
            } else {
                metrics.counter("crud.ventas.transicion_ignorada").increment();
                log.info("Resultado repetido ignorado ventaId={} estadoActual={}", ventaId, v.getStatus());
            }
        }, () -> log.warn("ventas-procesadas para venta inexistente ventaId={}", ventaId));
    }

    @Transactional
    public void aplicarRechazada(UUID ventaId, String etapa, String motivo) {
        ventas.findById(ventaId).ifPresentOrElse(v -> {
            if (v.marcarRechazada(etapa, motivo)) {
                metrics.counter("crud.ventas.estado", "status", "REJECTED").increment();
                log.info("Venta REJECTED ventaId={} correlationId={} etapa={} motivo={}", ventaId, v.getCorrelationId(), etapa, motivo);
            } else {
                metrics.counter("crud.ventas.transicion_ignorada").increment();
            }
        }, () -> log.warn("ventas-rechazadas para venta inexistente ventaId={}", ventaId));
    }

    @Transactional(readOnly = true)
    public List<Venta> procesadas() {
        // Filtro EXPLÍCITO por estado persistido: el panel nunca ve PENDING ni REJECTED.
        return ventas.findByStatusOrderByUpdatedAtDesc(EstadoVenta.PROCESSED);
    }

    @Transactional(readOnly = true)
    public List<Venta> deCliente(String clienteId) { return ventas.findTop50ByClienteIdOrderByCreatedAtDesc(clienteId); }

    @Transactional(readOnly = true)
    public Optional<Venta> buscar(UUID id) { return ventas.findById(id); }
}
