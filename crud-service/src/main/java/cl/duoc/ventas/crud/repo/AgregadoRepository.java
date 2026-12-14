package cl.duoc.ventas.crud.repo;

import cl.duoc.ventas.crud.domain.AgregadoVentana;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;

public interface AgregadoRepository extends JpaRepository<AgregadoVentana, String> {
    List<AgregadoVentana> findTop100ByOrderByWindowStartDesc();
}
