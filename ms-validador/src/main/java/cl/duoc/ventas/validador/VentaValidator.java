package cl.duoc.ventas.validador;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ArrayNode;
import com.fasterxml.jackson.databind.node.ObjectNode;

import java.math.BigDecimal;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.format.DateTimeParseException;
import java.util.Locale;
import java.util.UUID;

/**
 * Responsabilidad ÚNICA: ¿el evento está bien formado y cumple reglas básicas?
 * - Estructura/esquema: schemaVersion, campos requeridos, tipos, UUID.
 * - eventTime parseable y no en el futuro (tolerancia de reloj 5 min).
 * - Reglas básicas: 1..100 ítems, cantidad 1..100, precio > 0.
 * NO calcula totales, descuentos ni ventanas: eso es del ms-procesamiento (regla de negocio).
 * Normaliza: tiendaId en mayúsculas sin espacios, eventTime en UTC ISO-8601.
 * Clase pura (sin Kafka) para probarla con tests unitarios.
 */
public class VentaValidator {

    public static final int MAX_ITEMS = 100;
    public static final int MAX_CANTIDAD = 100;
    private static final Duration TOLERANCIA_FUTURO = Duration.ofMinutes(5);

    public record Resultado(boolean valido, String motivo, ObjectNode normalizado) {
        static Resultado ok(ObjectNode n) { return new Resultado(true, null, n); }
        static Resultado error(String motivo) { return new Resultado(false, motivo, null); }
    }

    private final ObjectMapper om;
    private final Clock clock;

    public VentaValidator(ObjectMapper om, Clock clock) { this.om = om; this.clock = clock; }

    public Resultado validar(String payload) {
        JsonNode raw;
        try {
            raw = om.readTree(payload);
        } catch (Exception e) {
            return Resultado.error("JSON_MALFORMADO");
        }
        if (raw == null || !raw.isObject()) return Resultado.error("JSON_NO_ES_OBJETO");

        if (raw.path("schemaVersion").asInt(-1) != 1) return Resultado.error("SCHEMA_VERSION_NO_SOPORTADA");
        for (String campo : new String[]{"eventId", "ventaId", "correlationId", "clienteId", "tiendaId", "eventTime"}) {
            if (!raw.path(campo).isTextual() || raw.path(campo).asText().isBlank())
                return Resultado.error("CAMPO_REQUERIDO_" + campo);
        }
        try { UUID.fromString(raw.path("ventaId").asText()); }
        catch (IllegalArgumentException e) { return Resultado.error("VENTA_ID_NO_UUID"); }

        Instant eventTime;
        try { eventTime = Instant.parse(raw.path("eventTime").asText()); }
        catch (DateTimeParseException e) { return Resultado.error("EVENT_TIME_INVALIDO"); }
        if (eventTime.isAfter(clock.instant().plus(TOLERANCIA_FUTURO))) return Resultado.error("EVENT_TIME_EN_EL_FUTURO");

        JsonNode items = raw.path("items");
        if (!items.isArray() || items.isEmpty()) return Resultado.error("SIN_ITEMS");
        if (items.size() > MAX_ITEMS) return Resultado.error("DEMASIADOS_ITEMS");

        ArrayNode itemsNorm = om.createArrayNode();
        for (JsonNode it : items) {
            if (!it.path("productoId").isTextual() || it.path("productoId").asText().isBlank())
                return Resultado.error("ITEM_SIN_PRODUCTO");
            if (!it.path("cantidad").isIntegralNumber()) return Resultado.error("CANTIDAD_NO_ENTERA");
            int cantidad = it.path("cantidad").asInt();
            if (cantidad <= 0) return Resultado.error("CANTIDAD_MENOR_O_IGUAL_A_CERO");
            if (cantidad > MAX_CANTIDAD) return Resultado.error("CANTIDAD_EXCEDE_MAXIMO");
            if (!it.path("precioUnitario").isNumber()) return Resultado.error("PRECIO_AUSENTE_O_PRODUCTO_DESCONOCIDO");
            BigDecimal precio = it.path("precioUnitario").decimalValue();
            if (precio.signum() <= 0) return Resultado.error("PRECIO_NO_POSITIVO");

            ObjectNode n = itemsNorm.addObject();
            n.put("productoId", it.path("productoId").asText().trim());
            n.put("cantidad", cantidad);
            n.put("precioUnitario", precio);
        }

        ObjectNode out = om.createObjectNode();
        out.put("schemaVersion", 1);
        out.put("eventType", "VentaValidada");
        out.put("eventId", raw.path("eventId").asText());
        out.put("ventaId", raw.path("ventaId").asText());
        out.put("correlationId", raw.path("correlationId").asText());
        out.put("clienteId", raw.path("clienteId").asText());
        out.put("tiendaId", raw.path("tiendaId").asText().trim().toUpperCase(Locale.ROOT));
        out.put("eventTime", eventTime.toString());
        out.put("validatedAt", clock.instant().toString());
        out.set("items", itemsNorm);
        return Resultado.ok(out);
    }
}
