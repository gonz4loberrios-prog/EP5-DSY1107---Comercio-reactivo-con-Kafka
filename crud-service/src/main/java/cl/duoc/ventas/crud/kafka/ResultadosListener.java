package cl.duoc.ventas.crud.kafka;

import cl.duoc.ventas.crud.domain.AgregadoVentana;
import cl.duoc.ventas.crud.repo.AgregadoRepository;
import cl.duoc.ventas.crud.service.VentaService;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.kafka.annotation.KafkaListener;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.UUID;

/** Consume los resultados finales del pipeline y los persiste en PostgreSQL. */
@Component
public class ResultadosListener {
    private static final Logger log = LoggerFactory.getLogger(ResultadosListener.class);
    private final VentaService service;
    private final AgregadoRepository agregados;
    private final ObjectMapper om;

    public ResultadosListener(VentaService service, AgregadoRepository agregados, ObjectMapper om) {
        this.service = service; this.agregados = agregados; this.om = om;
    }

    @KafkaListener(topics = "${ventas.topics.procesadas:ventas-procesadas}", groupId = "crud-service")
    public void onProcesada(String json) throws Exception {
        JsonNode n = om.readTree(json);
        UUID id = uuid(n.path("ventaId").asText(null));
        if (id == null) { log.warn("ventas-procesadas sin ventaId valido: {}", json); return; }
        service.aplicarProcesada(id, n.path("subtotal").decimalValue(), n.path("descuento").decimalValue(),
                n.path("total").decimalValue());
    }

    @KafkaListener(topics = "${ventas.topics.rechazadas:ventas-rechazadas}", groupId = "crud-service")
    public void onRechazada(String json) throws Exception {
        JsonNode n = om.readTree(json);
        UUID id = uuid(n.path("ventaId").asText(null));
        if (id == null) { log.warn("ventas-rechazadas sin ventaId correlacionable: {}", json); return; }
        service.aplicarRechazada(id, n.path("etapa").asText("DESCONOCIDA"), n.path("motivo").asText());
    }

    @KafkaListener(topics = "${ventas.topics.agregadas:ventas-agregadas}", groupId = "crud-service")
    @Transactional
    public void onAgregado(String json) throws Exception {
        JsonNode n = om.readTree(json);
        String tienda = n.path("tiendaId").asText();
        Instant ini = Instant.parse(n.path("windowStart").asText());
        Instant fin = Instant.parse(n.path("windowEnd").asText());
        String id = tienda + "@" + ini;
        AgregadoVentana a = agregados.findById(id).orElseGet(() -> new AgregadoVentana(id, tienda, ini, fin));
        a.actualizar(n.path("cantidadVentas").asLong(), new BigDecimal(n.path("montoTotal").asText("0")));
        agregados.save(a);
    }

    private static UUID uuid(String s) {
        try { return s == null ? null : UUID.fromString(s); } catch (IllegalArgumentException e) { return null; }
    }
}
