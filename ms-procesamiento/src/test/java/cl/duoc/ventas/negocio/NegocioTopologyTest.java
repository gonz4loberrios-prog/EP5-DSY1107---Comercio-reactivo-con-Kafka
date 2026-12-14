package cl.duoc.ventas.negocio;

import io.micrometer.core.instrument.simple.SimpleMeterRegistry;
import org.apache.kafka.common.serialization.Serdes;
import org.apache.kafka.common.serialization.StringDeserializer;
import org.apache.kafka.common.serialization.StringSerializer;
import org.apache.kafka.streams.StreamsBuilder;
import org.apache.kafka.streams.StreamsConfig;
import org.apache.kafka.streams.TestInputTopic;
import org.apache.kafka.streams.TestOutputTopic;
import org.apache.kafka.streams.TopologyTestDriver;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.time.Duration;
import java.util.Map;
import java.util.Properties;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;

class NegocioTopologyTest {
    private TopologyTestDriver driver;
    private TestInputTopic<String, String> entrada;
    private TestOutputTopic<String, String> procesadas, rechazadas, agregadas;
    private final SimpleMeterRegistry metrics = new SimpleMeterRegistry();

    @BeforeEach
    void setUp() {
        StreamsBuilder b = new StreamsBuilder();
        NegocioTopology.construir(b, new NegocioTopology.Config("ventas-validadas", "ventas-procesadas",
                "ventas-rechazadas", "ventas-agregadas", Duration.ofMinutes(1), Duration.ofSeconds(30),
                Duration.ofHours(24)), metrics);
        Properties p = new Properties();
        p.put(StreamsConfig.APPLICATION_ID_CONFIG, "test");
        p.put(StreamsConfig.BOOTSTRAP_SERVERS_CONFIG, "dummy:9092");
        p.put(StreamsConfig.DEFAULT_KEY_SERDE_CLASS_CONFIG, Serdes.StringSerde.class);
        p.put(StreamsConfig.DEFAULT_VALUE_SERDE_CLASS_CONFIG, Serdes.StringSerde.class);
        p.put(StreamsConfig.DEFAULT_TIMESTAMP_EXTRACTOR_CLASS_CONFIG, EventTimeExtractor.class);
        driver = new TopologyTestDriver(b.build(), p);
        entrada = driver.createInputTopic("ventas-validadas", new StringSerializer(), new StringSerializer());
        procesadas = driver.createOutputTopic("ventas-procesadas", new StringDeserializer(), new StringDeserializer());
        rechazadas = driver.createOutputTopic("ventas-rechazadas", new StringDeserializer(), new StringDeserializer());
        agregadas = driver.createOutputTopic("ventas-agregadas", new StringDeserializer(), new StringDeserializer());
    }

    @AfterEach
    void tearDown() { driver.close(); }

    private String venta(String eventId, String eventTime, int cantidad, int precio) {
        return """
            {"schemaVersion":1,"eventType":"VentaValidada","eventId":"%s","ventaId":"%s","correlationId":"c",
             "clienteId":"u","tiendaId":"T1","eventTime":"%s",
             "items":[{"productoId":"P-1","cantidad":%d,"precioUnitario":%d}]}
            """.formatted(eventId, UUID.randomUUID(), eventTime, cantidad, precio);
    }

    @Test
    void ventaNormalCalculaDescuentoYTotal() {
        entrada.pipeInput("k", venta("e1", "2026-12-14T15:00:10Z", 2, 60000)); // 120000 -> 10% = 12000
        var r = Json.leer(procesadas.readValue());
        assertThat(r.path("subtotal").decimalValue()).isEqualByComparingTo("120000");
        assertThat(r.path("descuento").decimalValue()).isEqualByComparingTo("12000");
        assertThat(r.path("total").decimalValue()).isEqualByComparingTo("108000");
        assertThat(rechazadas.isEmpty()).isTrue();
    }

    @Test
    void eventIdDuplicadoNoGeneraDobleVentaNiDobleMonto() {
        String v = venta("e-dup", "2026-12-14T15:00:10Z", 1, 1000);
        entrada.pipeInput("k", v);
        entrada.pipeInput("k", v);
        assertThat(procesadas.readValuesToList()).hasSize(1);
        Map<String, String> agg = agregadas.readKeyValuesToMap();
        assertThat(Json.leer(agg.get("T1@2026-12-14T15:00:00Z")).path("montoTotal").asText()).isEqualTo("1000");
        assertThat(metrics.counter("negocio.duplicados").count()).isEqualTo(1.0);
    }

    @Test
    void ventaQueSuperaLimiteSeRechazaEnNegocio() {
        entrada.pipeInput("k", venta("e-big", "2026-12-14T15:00:10Z", 100, 30000)); // 3.000.000 - 10% > 2.000.000
        assertThat(procesadas.isEmpty()).isTrue();
        var r = Json.leer(rechazadas.readValue());
        assertThat(r.path("etapa").asText()).isEqualTo("NEGOCIO");
        assertThat(r.path("motivo").asText()).isEqualTo("MONTO_SUPERA_LIMITE_POR_VENTA");
    }

    @Test
    void tardioDentroDeGraciaEntraAVentanaYFueraDeGraciaSoloSeProcesa() {
        entrada.pipeInput("k", venta("a", "2026-12-14T15:01:10Z", 1, 1000)); // stream time 15:01:10
        entrada.pipeInput("k", venta("b", "2026-12-14T15:00:50Z", 1, 500));  // ventana 15:00 cierra 15:01:30 -> entra
        entrada.pipeInput("k", venta("c", "2026-12-14T15:10:00Z", 1, 1000)); // stream time 15:10
        entrada.pipeInput("k", venta("d", "2026-12-14T15:00:20Z", 1, 700));  // ventana 15:00 ya cerró -> fuera de gracia

        assertThat(procesadas.readValuesToList()).hasSize(4); // las 4 ventas quedan PROCESSED
        Map<String, String> agg = agregadas.readKeyValuesToMap();
        assertThat(Json.leer(agg.get("T1@2026-12-14T15:00:00Z")).path("montoTotal").asText()).isEqualTo("500");
        assertThat(metrics.counter("negocio.eventos_tardios", "resultado", "fuera_de_gracia").count()).isEqualTo(1.0);
    }
}
