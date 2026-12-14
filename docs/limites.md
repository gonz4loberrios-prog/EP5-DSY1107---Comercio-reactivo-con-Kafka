# Límites conocidos (decláralos en la defensa)

- **Un solo manager Swarm.** Si cae, los workers siguen ejecutando sus tareas, pero nadie puede reprogramar, escalar ni desplegar. Con 2 managers tampoco hay tolerancia, porque Raft necesita mayoría (2 de 2). Producción: 3 o 5 managers en AZ distintas.
- **El ASG agrega capacidad, no réplicas.** Swarm no rebalancea las tareas que ya corren cuando aparece un nodo. Hay que escalar el servicio (`docker service scale`) o forzar un update. No existe autoscaling de contenedores por CPU o lag sin un controlador aparte.
- **Kafka con 2 brokers y RF=2.** Con un broker caído las particiones quedan con ISR=1. Con min.isr=1 se sigue escribiendo, pero sin redundancia. **ZooKeeper único** en kafka-1: si cae kafka-1, no hay elección de líder ni cambios de metadata. Producción: 3 brokers, RF=3, min.isr=2, KRaft.
- **Exactly-once (EOS v2)** en Kafka Streams evita duplicados por reintentos *dentro* de Kafka, pero no duplicados de negocio (el mismo evento reenviado por el Outbox o por otro productor). Por eso existe la deduplicación por eventId, con alcance de 24 h (retención del store).
- **Outbox at-least-once:** si el relay publica y cae antes de marcar la fila, el evento sale dos veces. Lo absorben el dedupe y las transiciones idempotentes del CRUD.
- **RDS Single-AZ** con 1 día de backup, por costo. Producción: Multi-AZ, más retención y snapshots manuales antes de cada migración.
- **NAT único** en una AZ: si cae la AZ, las privadas pierden egress. Producción: un NAT por AZ o VPC endpoints (SSM, ECR, S3, Logs).
- **HTTP entre CloudFront y el ALB** y dentro de la VPC (sin TLS interno). Producción: certificado ACM en el ALB con dominio propio (Route 53 Alias).
- **Eventos fuera de gracia:** la venta queda PROCESSED, pero no entra al agregado de su ventana (ya cerrada). Se registra en log y en la métrica `negocio_eventos_tardios_total{resultado="fuera_de_gracia"}`.
