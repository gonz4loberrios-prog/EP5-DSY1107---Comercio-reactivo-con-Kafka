package cl.duoc.ventas.negocio;

import io.micrometer.core.instrument.MeterRegistry;
import org.apache.kafka.streams.KeyValue;
import org.apache.kafka.streams.processor.PunctuationType;
import org.apache.kafka.streams.processor.api.FixedKeyProcessor;
import org.apache.kafka.streams.processor.api.FixedKeyProcessorContext;
import org.apache.kafka.streams.processor.api.FixedKeyRecord;
import org.apache.kafka.streams.state.KeyValueIterator;
import org.apache.kafka.streams.state.KeyValueStore;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.time.Duration;
import java.util.ArrayList;
import java.util.List;

/**
 * Idempotencia por eventId. La clave del registro YA es el eventId (se reparticionó antes), así todas las
 * copias de un mismo evento caen en la misma tarea y el mismo store.
 * El store es persistente y tiene changelog en Kafka (RF=2): si la tarea se mueve a otro worker, se restaura.
 * Alcance: duplicados dentro de la retención configurada (por defecto 24 h).
 */
public class DedupProcessor implements FixedKeyProcessor<String, String, String> {
    private static final Logger log = LoggerFactory.getLogger(DedupProcessor.class);

    private final String storeName;
    private final Duration retencion;
    private final MeterRegistry metrics;
    private FixedKeyProcessorContext<String, String> ctx;
    private KeyValueStore<String, Long> vistos;

    public DedupProcessor(String storeName, Duration retencion, MeterRegistry metrics) {
        this.storeName = storeName; this.retencion = retencion; this.metrics = metrics;
    }

    @Override
    public void init(FixedKeyProcessorContext<String, String> context) {
        this.ctx = context;
        this.vistos = context.getStateStore(storeName);
        context.schedule(Duration.ofMinutes(5), PunctuationType.WALL_CLOCK_TIME, this::purgar);
    }

    @Override
    public void process(FixedKeyRecord<String, String> record) {
        String eventId = record.key();
        if (eventId == null) return;
        if (vistos.get(eventId) != null) {
            metrics.counter("negocio.duplicados").increment();
            log.warn("Evento duplicado descartado eventId={} ventaId={}", eventId, Json.campo(record.value(), "ventaId"));
            return;
        }
        vistos.put(eventId, System.currentTimeMillis());
        ctx.forward(record);
    }

    private void purgar(long ahora) {
        long limite = ahora - retencion.toMillis();
        List<String> borrar = new ArrayList<>();
        try (KeyValueIterator<String, Long> it = vistos.all()) {
            while (it.hasNext()) {
                KeyValue<String, Long> kv = it.next();
                if (kv.value < limite) borrar.add(kv.key);
            }
        }
        borrar.forEach(vistos::delete);
    }
}
