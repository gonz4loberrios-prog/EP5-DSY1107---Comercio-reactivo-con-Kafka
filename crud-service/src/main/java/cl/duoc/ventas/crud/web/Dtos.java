package cl.duoc.ventas.crud.web;

import cl.duoc.ventas.crud.domain.AgregadoVentana;
import cl.duoc.ventas.crud.domain.Venta;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotEmpty;
import jakarta.validation.constraints.NotNull;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;

/** DTOs HTTP del MS CRUD (contrato interno BFF -> CRUD). */
public final class Dtos {
    private Dtos() { }

    /**
     * El CRUD solo exige forma mínima para poder persistir. Las reglas de cantidad/precio
     * NO se validan aquí: son responsabilidad del ms-validador (así la venta queda trazable como REJECTED).
     */
    public record CrearVentaRequest(@NotBlank String tiendaId,
                                    @NotEmpty List<@Valid ItemRequest> items,
                                    Instant eventTime) { }

    public record ItemRequest(@NotBlank String productoId, @NotNull Integer cantidad) { }

    public record VentaResponse(String id, String eventId, String correlationId, String clienteId, String tiendaId,
                                String status, BigDecimal subtotal, BigDecimal descuento, BigDecimal total,
                                String etapaRechazo, String motivoRechazo, JsonNode items,
                                Instant eventTime, Instant createdAt, Instant updatedAt) {
        public static VentaResponse de(Venta v, ObjectMapper om) {
            JsonNode items;
            try { items = om.readTree(v.getItemsJson()); } catch (Exception e) { items = null; }
            return new VentaResponse(v.getId().toString(), v.getEventId(), v.getCorrelationId(), v.getClienteId(),
                    v.getTiendaId(), v.getStatus().name(), v.getSubtotal(), v.getDescuento(), v.getTotal(),
                    v.getEtapaRechazo(), v.getMotivoRechazo(), items, v.getEventTime(), v.getCreatedAt(), v.getUpdatedAt());
        }
    }

    public record AgregadoResponse(String tiendaId, Instant windowStart, Instant windowEnd,
                                   long cantidadVentas, BigDecimal montoTotal) {
        public static AgregadoResponse de(AgregadoVentana a) {
            return new AgregadoResponse(a.getTiendaId(), a.getWindowStart(), a.getWindowEnd(),
                    a.getCantidadVentas(), a.getMontoTotal());
        }
    }
}
