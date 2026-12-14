package cl.duoc.ventas.crud.domain;

import jakarta.persistence.*;
import java.math.BigDecimal;
import java.time.Instant;

/** Proyección de ventas-agregadas (ventanas por tienda calculadas con eventTime en ms-procesamiento). */
@Entity
@Table(name = "agregados_ventana")
public class AgregadoVentana {
    @Id
    private String id; // tiendaId@windowStart
    @Column(name = "tienda_id", nullable = false)
    private String tiendaId;
    @Column(name = "window_start", nullable = false)
    private Instant windowStart;
    @Column(name = "window_end", nullable = false)
    private Instant windowEnd;
    @Column(name = "cantidad_ventas", nullable = false)
    private long cantidadVentas;
    @Column(name = "monto_total", nullable = false)
    private BigDecimal montoTotal;
    @Column(name = "updated_at", nullable = false)
    private Instant updatedAt;

    protected AgregadoVentana() { }

    public AgregadoVentana(String id, String tiendaId, Instant windowStart, Instant windowEnd) {
        this.id = id; this.tiendaId = tiendaId; this.windowStart = windowStart; this.windowEnd = windowEnd;
        this.montoTotal = java.math.BigDecimal.ZERO;
        this.updatedAt = Instant.now();
    }

    /** Kafka Streams emite el acumulado completo de la ventana: se sobrescribe (upsert), no se suma. */
    public void actualizar(long cantidad, BigDecimal monto) {
        this.cantidadVentas = cantidad; this.montoTotal = monto; this.updatedAt = Instant.now();
    }

    public String getId() { return id; }
    public String getTiendaId() { return tiendaId; }
    public Instant getWindowStart() { return windowStart; }
    public Instant getWindowEnd() { return windowEnd; }
    public long getCantidadVentas() { return cantidadVentas; }
    public BigDecimal getMontoTotal() { return montoTotal; }
}
