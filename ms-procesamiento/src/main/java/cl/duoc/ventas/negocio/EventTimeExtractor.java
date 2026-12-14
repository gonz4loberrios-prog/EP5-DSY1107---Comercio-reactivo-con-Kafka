package cl.duoc.ventas.negocio;

import org.apache.kafka.clients.consumer.ConsumerRecord;
import org.apache.kafka.streams.processor.TimestampExtractor;

import java.time.Instant;

/**
 * Las ventanas usan el TIEMPO DEL EVENTO (cuándo ocurrió la venta), no cuándo llegó a Kafka.
 * Si el campo no se puede leer, se usa el timestamp del registro (nunca se bloquea el pipeline).
 */
public class EventTimeExtractor implements TimestampExtractor {
    @Override
    public long extract(ConsumerRecord<Object, Object> record, long partitionTime) {
        Object v = record.value();
        if (v instanceof String s) {
            try {
                String t = Json.leer(s).path("eventTime").asText(null);
                if (t != null) return Instant.parse(t).toEpochMilli();
            } catch (Exception ignored) { /* cae al timestamp del registro */ }
        }
        return record.timestamp() >= 0 ? record.timestamp() : partitionTime;
    }
}
