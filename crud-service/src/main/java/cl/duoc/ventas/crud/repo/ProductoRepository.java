package cl.duoc.ventas.crud.repo;

import cl.duoc.ventas.crud.domain.Producto;
import org.springframework.data.jpa.repository.JpaRepository;

public interface ProductoRepository extends JpaRepository<Producto, String> { }
