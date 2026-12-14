package cl.duoc.ventas.negocio;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;

final class Json {
    static final ObjectMapper OM = new ObjectMapper();
    private Json() { }

    static JsonNode leer(String s) {
        try { return OM.readTree(s); } catch (Exception e) { throw new IllegalArgumentException("JSON inválido", e); }
    }

    static String campo(String json, String nombre) { return leer(json).path(nombre).asText(null); }
}
