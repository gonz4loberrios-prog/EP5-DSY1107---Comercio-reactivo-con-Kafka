package cl.duoc.ventas.validador;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ObjectNode;
import io.micrometer.core.instrument.MeterRegistry;
import org.apache.kafka.clients.consumer.ConsumerRecord;
import org.apache.kafka.clients.producer.ProducerRecord;
import org.apache.kafka.common.header.Header;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.slf4j.MDC;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.kafka.annotation.KafkaListener;
import org.springframework.kafka.core.KafkaTemplate;
import org.springframework.stereotype.Component;

import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.util.concurrent.TimeUnit;

/**
 * ventas-raw -> (válido) ventas-validadas
 *            -> (inválido) ventas-raw-dlq  [payload ORIGINAL intacto + headers con motivo y offset]
 *                          ventas-rechazadas [evento correlacionable para que el CRUD marque REJECTED]
 * Un inválido NUNCA lanza excepción: se desvía y el consumidor sigue con el siguiente mensaje.
 */
@Component
public class ValidadorListener {
    private static final Logger log = LoggerFactory.getLogger(ValidadorListener.class);

    private final VentaValidator validator;
    private final KafkaTemplate<String, String> kafka;
    private final ObjectMapper om;
    private final MeterRegistry metrics;
    private final String topicValidadas, topicDlq, topicRechazadas;

    public ValidadorListener(VentaValidator validator, KafkaTemplate<String, String> kafka, ObjectMapper om,
                             MeterRegistry metrics,
                             @Value("${ventas.topics.validadas}") String topicValidadas,
                             @Value("${ventas.topics.dlq}") String topicDlq,
                             @Value("${ventas.topics.rechazadas}") String topicRechazadas) {
        this.validator = validator; this.kafka = kafka; this.om = om; this.metrics = metrics;
        this.topicValidadas = topicValidadas; this.topicDlq = topicDlq; this.topicRechazadas = topicRechazadas;
    }

    @KafkaListener(topics = "${ventas.topics.raw}", groupId = "ms-validador")
    public void onRaw(ConsumerRecord<String, String> rec) throws Exception {
        String corr = header(rec, "correlationId");
        MDC.put("correlationId", corr == null ? "-" : corr);
        try {
            VentaValidator.Resultado r = validator.validar(rec.value());
            if (r.valido()) {
                String ventaId = r.normalizado().path("ventaId").asText();
                ProducerRecord<String, String> out = new ProducerRecord<>(topicValidadas, ventaId, r.normalizado().toString());
                copiarCorrelacion(out, r.normalizado().path("correlationId").asText());
                kafka.send(out).get(10, TimeUnit.SECONDS);
                metrics.counter("validador.eventos", "resultado", "valido").increment();
                log.info("Venta validada ventaId={} eventId={}", ventaId, r.normalizado().path("eventId").asText());
            } else {
                enviarADlq(rec, r.motivo());
                publicarRechazo(rec.value(), r.motivo(), corr);
                metrics.counter("validador.eventos", "resultado", "invalido", "motivo", r.motivo()).increment();
                log.warn("Venta inválida enviada a DLQ motivo={} partition={} offset={}", r.motivo(), rec.partition(), rec.offset());
            }
        } finally {
            MDC.remove("correlationId");
        }
    }

    private void enviarADlq(ConsumerRecord<String, String> rec, String motivo) throws Exception {
        ProducerRecord<String, String> dlq = new ProducerRecord<>(topicDlq, rec.key(), rec.value()); // original sin tocar
        dlq.headers().add("x-motivo", bytes(motivo));
        dlq.headers().add("x-etapa", bytes("VALIDACION"));
        dlq.headers().add("x-original-topic", bytes(rec.topic()));
        dlq.headers().add("x-original-partition", bytes(String.valueOf(rec.partition())));
        dlq.headers().add("x-original-offset", bytes(String.valueOf(rec.offset())));
        dlq.headers().add("x-rechazado-en", bytes(Instant.now().toString()));
        String corr = header(rec, "correlationId");
        if (corr != null) dlq.headers().add("correlationId", bytes(corr));
        kafka.send(dlq).get(10, TimeUnit.SECONDS);
    }

    /** Solo si el payload trae un ventaId legible: sin él no hay fila que correlacionar en PostgreSQL. */
    private void publicarRechazo(String payload, String motivo, String corrHeader) throws Exception {
        JsonNode n;
        try { n = om.readTree(payload); } catch (Exception e) { return; }
        if (n == null || !n.path("ventaId").isTextual()) return;
        ObjectNode r = om.createObjectNode();
        r.put("schemaVersion", 1);
        r.put("eventType", "VentaRechazada");
        r.put("ventaId", n.path("ventaId").asText());
        r.put("eventId", n.path("eventId").asText(null));
        r.put("correlationId", n.path("correlationId").asText(corrHeader));
        r.put("etapa", "VALIDACION");
        r.put("motivo", motivo);
        r.put("rechazadoEn", Instant.now().toString());
        ProducerRecord<String, String> out = new ProducerRecord<>(topicRechazadas, r.path("ventaId").asText(), r.toString());
        copiarCorrelacion(out, r.path("correlationId").asText(null));
        kafka.send(out).get(10, TimeUnit.SECONDS);
    }

    private static void copiarCorrelacion(ProducerRecord<String, String> out, String corr) {
        if (corr != null) out.headers().add("correlationId", bytes(corr));
    }

    private static String header(ConsumerRecord<String, String> rec, String name) {
        Header h = rec.headers().lastHeader(name);
        return h == null ? null : new String(h.value(), StandardCharsets.UTF_8);
    }

    private static byte[] bytes(String s) { return s.getBytes(StandardCharsets.UTF_8); }
}
