package cl.duoc.ventas.negocio;

import io.micrometer.core.instrument.MeterRegistry;
import org.apache.kafka.streams.processor.api.FixedKeyProcessor;
import org.apache.kafka.streams.processor.api.FixedKeyProcessorContext;
import org.apache.kafka.streams.processor.api.FixedKeyRecord;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.time.Duration;
import java.time.Instant;

/**
 * Telemetría de eventos fuera de orden ANTES de la agregación por ventana.
 *  - tardío dentro de gracia: entra a su ventana correcta (por eventTime).
 *  - fuera de gracia: la venta ya fue PROCESSED (no es un mensaje inválido), pero Kafka Streams la excluye
 *    del agregado porque su ventana ya cerró. Se deja log + métrica para observarlo.
 */
public class MarcadorTardio implements FixedKeyProcessor<String, String, String> {
    private static final Logger log = LoggerFactory.getLogger(MarcadorTardio.class);
    private final long tamano, gracia;
    private final MeterRegistry metrics;
    private FixedKeyProcessorContext<String, String> ctx;

    public MarcadorTardio(Duration ventana, Duration gracia, MeterRegistry metrics) {
        this.tamano = ventana.toMillis(); this.gracia = gracia.toMillis(); this.metrics = metrics;
    }

    @Override
    public void init(FixedKeyProcessorContext<String, String> context) { this.ctx = context; }

    @Override
    public void process(FixedKeyRecord<String, String> record) {
        long ts = record.timestamp();
        long streamTime = ctx.currentStreamTimeMs();
        long finVentana = (ts / tamano) * tamano + tamano;
        if (finVentana + gracia <= streamTime) {
            metrics.counter("negocio.eventos_tardios", "resultado", "fuera_de_gracia").increment();
            log.warn("FUERA_DE_GRACIA ventaId={} eventTime={} streamTime={} -> procesada, excluida del agregado",
                    Json.campo(record.value(), "ventaId"), Instant.ofEpochMilli(ts), Instant.ofEpochMilli(streamTime));
        } else if (ts < streamTime) {
            metrics.counter("negocio.eventos_tardios", "resultado", "dentro_de_gracia").increment();
            log.info("Evento tardío dentro de gracia ventaId={} eventTime={}", Json.campo(record.value(), "ventaId"), Instant.ofEpochMilli(ts));
        }
        ctx.forward(record);
    }
}
