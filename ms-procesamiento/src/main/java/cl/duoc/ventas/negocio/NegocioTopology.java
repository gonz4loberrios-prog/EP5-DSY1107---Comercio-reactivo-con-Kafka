package cl.duoc.ventas.negocio;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.node.ObjectNode;
import io.micrometer.core.instrument.MeterRegistry;
import org.apache.kafka.common.serialization.Serdes;
import org.apache.kafka.common.utils.Bytes;
import org.apache.kafka.streams.KeyValue;
import org.apache.kafka.streams.StreamsBuilder;
import org.apache.kafka.streams.kstream.*;
import org.apache.kafka.streams.state.Stores;
import org.apache.kafka.streams.state.WindowStore;

import java.math.BigDecimal;
import java.time.Duration;
import java.time.Instant;
import java.util.Map;

/**
 * ventas-validadas
 *   -> repartition por eventId -> dedup (store persistente)
 *   -> reglas de negocio
 *        -> VentaProcesada  -> ventas-procesadas (key ventaId)
 *        -> VentaRechazada  -> ventas-rechazadas (key ventaId)
 *   procesadas -> repartition por tiendaId -> ventana tumbling por eventTime (tamaño + gracia)
 *        -> ventas-agregadas (key tiendaId@inicioVentana)
 */
public final class NegocioTopology {
    public static final String DEDUP_STORE = "dedup-event-id";

    public record Config(String entrada, String procesadas, String rechazadas, String agregadas,
                         Duration ventana, Duration gracia, Duration retencionDedup) { }

    private NegocioTopology() { }

    public static void construir(StreamsBuilder b, Config c, MeterRegistry m) {
        b.addStateStore(Stores.keyValueStoreBuilder(
                Stores.persistentKeyValueStore(DEDUP_STORE), Serdes.String(), Serdes.Long()));

        KStream<String, String> unicas = b.stream(c.entrada(), Consumed.with(Serdes.String(), Serdes.String()))
                .selectKey((k, v) -> Json.campo(v, "eventId"), Named.as("clave-event-id"))
                .repartition(Repartitioned.<String, String>with(Serdes.String(), Serdes.String()).withName("por-event-id"))
                .processValues(() -> new DedupProcessor(DEDUP_STORE, c.retencionDedup(), m), Named.as("dedup"), DEDUP_STORE);

        Map<String, KStream<String, String>> ramas = unicas
                .mapValues(ReglasNegocio::aplicar, Named.as("reglas-negocio"))
                .selectKey((k, v) -> Json.campo(v, "ventaId"), Named.as("clave-venta-id"))
                .split(Named.as("resultado-"))
                .branch((k, v) -> ReglasNegocio.esProcesada(v), Branched.as("ok"))
                .defaultBranch(Branched.as("rechazo"));

        KStream<String, String> procesadas = ramas.get("resultado-ok")
                .peek((k, v) -> m.counter("negocio.ventas", "resultado", "procesada").increment());
        procesadas.to(c.procesadas(), Produced.with(Serdes.String(), Serdes.String()));

        ramas.get("resultado-rechazo")
                .peek((k, v) -> m.counter("negocio.ventas", "resultado", "rechazada").increment())
                .to(c.rechazadas(), Produced.with(Serdes.String(), Serdes.String()));

        procesadas
                .selectKey((k, v) -> Json.campo(v, "tiendaId"), Named.as("clave-tienda"))
                .repartition(Repartitioned.<String, String>with(Serdes.String(), Serdes.String()).withName("por-tienda"))
                .processValues(() -> new MarcadorTardio(c.ventana(), c.gracia(), m), Named.as("marcador-tardio"))
                .groupByKey(Grouped.with(Serdes.String(), Serdes.String()))
                .windowedBy(TimeWindows.ofSizeAndGrace(c.ventana(), c.gracia()))
                .aggregate(() -> "{\"cantidadVentas\":0,\"montoTotal\":\"0\"}",
                        (tienda, venta, acc) -> sumar(venta, acc),
                        Named.as("agregar-ventana"),
                        Materialized.<String, String, WindowStore<Bytes, byte[]>>as("agregados-por-tienda")
                                .withKeySerde(Serdes.String()).withValueSerde(Serdes.String()))
                .toStream(Named.as("agregados-stream"))
                .map((wk, acc) -> KeyValue.pair(
                        wk.key() + "@" + Instant.ofEpochMilli(wk.window().start()),
                        salida(wk.key(), wk.window().start(), wk.window().end(), acc)), Named.as("formato-agregado"))
                .to(c.agregadas(), Produced.with(Serdes.String(), Serdes.String()));
    }

    static String sumar(String venta, String acc) {
        JsonNode a = Json.leer(acc);
        BigDecimal monto = new BigDecimal(a.path("montoTotal").asText("0"))
                .add(Json.leer(venta).path("total").decimalValue());
        ObjectNode n = Json.OM.createObjectNode();
        n.put("cantidadVentas", a.path("cantidadVentas").asLong() + 1);
        n.put("montoTotal", monto.toPlainString());
        return n.toString();
    }

    static String salida(String tienda, long inicio, long fin, String acc) {
        JsonNode a = Json.leer(acc);
        ObjectNode n = Json.OM.createObjectNode();
        n.put("schemaVersion", 1);
        n.put("eventType", "VentasAgregadasVentana");
        n.put("tiendaId", tienda);
        n.put("windowStart", Instant.ofEpochMilli(inicio).toString());
        n.put("windowEnd", Instant.ofEpochMilli(fin).toString());
        n.put("cantidadVentas", a.path("cantidadVentas").asLong());
        n.put("montoTotal", a.path("montoTotal").asText());
        return n.toString();
    }
}
