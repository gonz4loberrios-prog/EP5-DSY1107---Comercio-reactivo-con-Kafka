package cl.duoc.ventas.crud.domain;

import jakarta.persistence.*;
import java.math.BigDecimal;

@Entity
@Table(name = "productos")
public class Producto {
    @Id
    private String id;
    private String nombre;
    private BigDecimal precio;

    protected Producto() { }

    public Producto(String id, String nombre, BigDecimal precio) {
        this.id = id; this.nombre = nombre; this.precio = precio;
    }

    public String getId() { return id; }
    public String getNombre() { return nombre; }
    public BigDecimal getPrecio() { return precio; }
}
