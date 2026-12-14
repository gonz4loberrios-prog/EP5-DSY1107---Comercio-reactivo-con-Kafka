package cl.duoc.ventas.negocio;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.node.ObjectNode;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.Instant;

/**
 * Reglas de NEGOCIO (el evento ya viene validado estructuralmente por ms-validador):
 *  - subtotal = Σ cantidad × precioUnitario
 *  - descuento 10 % si el subtotal es >= $100.000 (redondeo a peso, HALF_UP)
 *  - total = subtotal - descuento
 *  - una venta cuyo total supera $2.000.000 se rechaza por política comercial (etapa NEGOCIO)
 */
public final class ReglasNegocio {
    public static final BigDecimal UMBRAL_DESCUENTO = new BigDecimal("100000");
    public static final BigDecimal TASA_DESCUENTO = new BigDecimal("0.10");
    public static final BigDecimal MONTO_MAXIMO = new BigDecimal("2000000");

    private ReglasNegocio() { }

    public static String aplicar(String validadaJson) {
        JsonNode v = Json.leer(validadaJson);
        BigDecimal subtotal = BigDecimal.ZERO;
        for (JsonNode it : v.path("items")) {
            subtotal = subtotal.add(it.path("precioUnitario").decimalValue()
                    .multiply(BigDecimal.valueOf(it.path("cantidad").asLong())));
        }
        subtotal = subtotal.setScale(0, RoundingMode.HALF_UP);
        BigDecimal descuento = subtotal.compareTo(UMBRAL_DESCUENTO) >= 0
                ? subtotal.multiply(TASA_DESCUENTO).setScale(0, RoundingMode.HALF_UP)
                : BigDecimal.ZERO;
        BigDecimal total = subtotal.subtract(descuento);

        ObjectNode out = Json.OM.createObjectNode();
        out.put("schemaVersion", 1);
        out.put("ventaId", v.path("ventaId").asText());
        out.put("eventId", v.path("eventId").asText());
        out.put("correlationId", v.path("correlationId").asText());
        out.put("tiendaId", v.path("tiendaId").asText());
        out.put("eventTime", v.path("eventTime").asText());
        if (total.compareTo(MONTO_MAXIMO) > 0) {
            out.put("eventType", "VentaRechazada");
            out.put("etapa", "NEGOCIO");
            out.put("motivo", "MONTO_SUPERA_LIMITE_POR_VENTA");
            out.put("rechazadoEn", Instant.now().toString());
        } else {
            out.put("eventType", "VentaProcesada");
            out.put("subtotal", subtotal);
            out.put("descuento", descuento);
            out.put("total", total);
            out.put("processedAt", Instant.now().toString());
        }
        return out.toString();
    }

    public static boolean esProcesada(String resultadoJson) {
        return "VentaProcesada".equals(Json.campo(resultadoJson, "eventType"));
    }
}
