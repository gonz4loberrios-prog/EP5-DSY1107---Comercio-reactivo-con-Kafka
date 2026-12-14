package cl.duoc.ventas.crud.domain;

import jakarta.persistence.*;
import java.math.BigDecimal;
import java.time.Instant;
import java.util.UUID;

@Entity
@Table(name = "ventas")
public class Venta {
    @Id
    private UUID id;
    @Column(name = "event_id", nullable = false, unique = true)
    private String eventId;
    @Column(name = "correlation_id", nullable = false)
    private String correlationId;
    @Column(name = "cliente_id", nullable = false)
    private String clienteId;
    @Column(name = "tienda_id", nullable = false)
    private String tiendaId;
    @Enumerated(EnumType.STRING)
    @Column(nullable = false)
    private EstadoVenta status;
    private BigDecimal subtotal;
    private BigDecimal descuento;
    private BigDecimal total;
    @Column(name = "motivo_rechazo")
    private String motivoRechazo;
    @Column(name = "etapa_rechazo")
    private String etapaRechazo;
    @Column(name = "items_json", nullable = false, columnDefinition = "text")
    private String itemsJson;
    @Column(name = "event_time", nullable = false)
    private Instant eventTime;
    @Column(name = "created_at", nullable = false)
    private Instant createdAt;
    @Column(name = "updated_at", nullable = false)
    private Instant updatedAt;
    @Version
    private long version;

    protected Venta() { }

    public static Venta pendiente(String eventId, String correlationId, String clienteId, String tiendaId,
                                  String itemsJson, Instant eventTime) {
        Venta v = new Venta();
        v.id = UUID.randomUUID();
        v.eventId = eventId;
        v.correlationId = correlationId;
        v.clienteId = clienteId;
        v.tiendaId = tiendaId;
        v.itemsJson = itemsJson;
        v.eventTime = eventTime;
        v.status = EstadoVenta.PENDING;
        v.createdAt = Instant.now();
        v.updatedAt = v.createdAt;
        return v;
    }

    /** @return true si cambió de estado; false si el evento llegó repetido o tarde (idempotente). */
    public boolean marcarProcesada(BigDecimal subtotal, BigDecimal descuento, BigDecimal total) {
        if (!status.puedeTransicionarA(EstadoVenta.PROCESSED)) return false;
        this.subtotal = subtotal; this.descuento = descuento; this.total = total;
        this.status = EstadoVenta.PROCESSED;
        this.updatedAt = Instant.now();
        return true;
    }

    public boolean marcarRechazada(String etapa, String motivo) {
        if (!status.puedeTransicionarA(EstadoVenta.REJECTED)) return false;
        this.etapaRechazo = etapa; this.motivoRechazo = motivo;
        this.status = EstadoVenta.REJECTED;
        this.updatedAt = Instant.now();
        return true;
    }

    public UUID getId() { return id; }
    public String getEventId() { return eventId; }
    public String getCorrelationId() { return correlationId; }
    public String getClienteId() { return clienteId; }
    public String getTiendaId() { return tiendaId; }
    public EstadoVenta getStatus() { return status; }
    public BigDecimal getSubtotal() { return subtotal; }
    public BigDecimal getDescuento() { return descuento; }
    public BigDecimal getTotal() { return total; }
    public String getMotivoRechazo() { return motivoRechazo; }
    public String getEtapaRechazo() { return etapaRechazo; }
    public String getItemsJson() { return itemsJson; }
    public Instant getEventTime() { return eventTime; }
    public Instant getCreatedAt() { return createdAt; }
    public Instant getUpdatedAt() { return updatedAt; }
}
