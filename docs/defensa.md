# Guion de defensa EP6 (5–10 min) + respuestas

Antes de empezar, ten abiertas:
1. El frontend (`frontend_https_url`) con sesión iniciada.
2. Una sesión SSM en el **manager** (`sudo -i; cd app`).
3. Grafana (port forward 3000).
4. Kafka UI (port forward 9000).
5. Una sesión SSM en **kafka-2**.
6. La consola AWS en VPC → Route tables.

**Plan B:** si el scale-out tarda, ten guardadas capturas de `docker node ls` y `docker service ps` de un ensayo previo.

| Tiempo | Qué muestras | Comando / acción |
|---|---|---|
| 0:00–1:00 | **Arquitectura y red** | Diagrama del README. Consola VPC → Route tables: pública `0.0.0.0/0 → igw`, privada `→ nat`, datos **sin ruta por defecto**. SGs: rds (5432 solo desde swarm), kafka (9092 desde swarm, 2181 self). Ninguna EC2 tiene IP pública. Abres SSM sin SSH. |
| 1:00–2:00 | **Identidad y API** | Vista *Identidad*: `GET /api/me` → 200 con `aud`, `iss`, `scp`. "Sin token" → 401. "Token alterado" → 401. "ID token" → 401 (aud de la SPA). |
| 2:00–3:00 | **Carrito** | Compra normal. En *Mis solicitudes* aparece **PENDING** y el panel no la muestra. A los segundos pasa a **PROCESSED** y aparece en el panel. Copia el `correlationId`. |
| 3:00–5:00 | **Procesamiento separado** | Kafka UI: el mismo `ventaId` en raw → validadas → procesadas. "Venta inválida (cantidad 0)" → REJECTED con motivo. `./scripts/demo/kafka.sh /examen-ventas dlq` muestra el payload original y los headers. `kafka.sh … invalido` (JSON roto) y luego otra compra normal → **sigue avanzando**. "Reenviar evento" en una venta PROCESSED → log `Evento duplicado descartado`, el total del panel no cambia. |
| 5:00–6:00 | **PostgreSQL y frontend** | En el manager: `docker run --rm -it postgres:16-alpine psql -h <rds_endpoint> -U ventas_app ventas` (la clave está en SSM; no la proyectes) y luego `select status,count(*) from ventas group by 1;`. El panel consulta solo `status='PROCESSED'`. |
| 6:00–7:30 | **Swarm scale-out** | `docker node ls` (manager Drain/Leader + 1 worker). `aws autoscaling set-desired-capacity --auto-scaling-group-name examen-ventas-workers --desired-capacity 2`. Explica bootstrap → SSM → join → lifecycle hook CONTINUE. `docker node ls` (2 workers Ready). `docker service scale examen_ms-procesamiento=3` y `docker service ps examen_ms-procesamiento` (tareas en ambos workers). |
| 7:30–8:30 | **Kafka y monitoreo** | `kafka.sh … topics` (RF=2, ISR=1,2). En kafka-2: `sudo docker stop kafka`. `topics` → ISR=1 y compra igual funciona. `sudo docker start kafka` y luego ISR=1,2 otra vez. Grafana: lag, procesadas, rechazadas, duplicados y latencia. Compra "tardía −20 s" (entra a la ventana) y "tardía −10 min" (PROCESSED, fuera del agregado; métrica fuera_de_gracia). |
| 8:30–10:00 | **Defensa** | Mejora prioritaria propuesta: **3 brokers con KRaft, RF=3, min.isr=2**, porque hoy la durabilidad depende de un broker cuando el otro cae y ZooKeeper es un SPOF. |

## Respuestas cortas a las preguntas de la pauta

**¿Por qué separaron validación y negocio?**
Tienen responsabilidades y contratos distintos. El validador no tiene estado y escala libre; el de negocio tiene estado (dedupe y ventanas) y escala hasta las particiones. Un payload basura termina en la DLQ sin tocar el procesador con estado, y se puede reprocesar `ventas-validadas` si cambia una regla. El costo es un topic más, un consumer group más que monitorear y un salto de latencia. Detalle en el ADR-001.

**¿Qué valida el primero y qué aplica el segundo?**
`VentaValidator.java` revisa esquema, tipos, UUID, eventTime, rangos de cantidad y precio, y normaliza (pruebas en `VentaValidatorTest`). `ReglasNegocio.java` calcula subtotal, descuento del 10 % y límite de $2M; `DedupProcessor` aplica idempotencia y la topología arma las ventanas (pruebas en `NegocioTopologyTest`).

**¿Cómo no se pierde la venta entre PENDING y Kafka?**
Con un Outbox transaccional: la venta y la fila outbox se guardan en la misma transacción. El relay publica con `acks=all` y producer idempotente, y marca la fila. Si Kafka está caído, la fila sigue pendiente y se reintenta (`OutboxPublisherTest`). Una repetición tiene el mismo `eventId`, así que el dedupe la descarta, y el CRUD solo transiciona desde PENDING.

**¿Por qué el panel solo muestra PROCESSED?**
El CRUD filtra `WHERE status='PROCESSED'` sobre el estado persistido. El frontend nunca lee topics, y las solicitudes PENDING se ven en otra vista.

**¿Qué token valida API Gateway?**
El access token de `ventas-api`. Valida firma JWKS, `iss` (`…/{tenant}/v2.0`), `aud` (client id de la API), `exp`/`nbf` y que `scp` contenga `Ventas.ReadWrite`. El ID token es para el cliente y tiene otra `aud`.

**¿Qué cambia al detener un broker con RF=2?**
El ISR baja a 1 y los líderes se mueven al broker vivo. Con `acks=all` y `min.insync.replicas=1` se sigue produciendo, pero sin redundancia. Con min.isr=2 se bloquearían las escrituras. Además ZooKeeper vive en kafka-1, así que detener kafka-1 es más grave que detener kafka-2.

**¿Exactly-once elimina duplicados?**
No. EOS v2 evita duplicados por reintentos y reprocesos dentro de Kafka Streams, pero un evento reenviado (Outbox o un productor externo) es un mensaje nuevo. Por eso hay dedupe por `eventId` y transiciones idempotentes en la BD.

**¿Cómo se agrega un worker de forma segura?**
Launch Template con IMDSv2 y disco cifrado. El user-data lee la IP del manager y el token worker desde SSM (SecureString, nunca en repo ni en user-data), hace `docker swarm join` y verifica `LocalNodeState=active`. Después completa el lifecycle hook (CONTINUE, o ABANDON si falla). El puerto 2377 solo se abre entre nodos del SG.

**¿Swarm reubica tareas al aparecer el worker?**
No rebalancea las tareas que ya corren. El nodo nuevo recibe tareas nuevas, por eso se escala el servicio o se usa `docker service update --force`, y se verifica con `docker service ps`.

**¿Qué indica el lag y qué harían si crece?**
Es la diferencia entre el último offset producido y el confirmado por el grupo. Si crece, revisaría throughput, errores, rebalanceos y CPU/memoria, y escalaría el consumidor hasta el número de particiones. Si ya está al máximo, agregaría particiones.

**¿Evento tardío válido?**
La ventana usa `eventTime` (no ingestion time) y la gracia es de 30 s. Dentro de la gracia entra a su ventana. Fuera de ella la venta igual queda PROCESSED (no es inválida), pero queda excluida del agregado, con log y métrica.

**¿Por qué Postgres fuera de Swarm?**
Un volumen local no se mueve con la tarea. RDS da almacenamiento persistente, backups/PITR, parches y subnets aisladas, y la credencial va por SSM y Docker secret.

**¿Qué hace pública o privada a una subnet?**
Su route table: es pública si tiene `0.0.0.0/0 → IGW`. La privada sale por NAT y la de datos no tiene ruta por defecto. No depende del nombre ni de `MapPublicIpOnLaunch`.

**¿Cómo se administra una EC2 privada sin SSH?**
SSM Agent con instance profile y salida HTTPS 443 a Systems Manager (por NAT o con endpoints `ssm`, `ssmmessages` y `ec2messages`). En el PC: AWS CLI + Session Manager plugin y `aws ssm start-session`.

**¿nip.io?**
Es DNS que codifica una IP en el hostname; no enruta tráfico. Las IP de un ALB cambian, así que se usa su DNS nativo o un Alias de Route 53 (aquí, además, CloudFront para tener HTTPS).

## Checklist de evidencias (capturas)
- [ ] Route tables de las 3 capas con sus asociaciones de subnet y AZ (`terraform output -raw route_tables_cli`)
- [ ] SGs de ALB, ALB interno, Swarm, Kafka y RDS
- [ ] Sesión SSM abierta y EC2 sin IP pública
- [ ] 200 con access token / 401 sin token / 401 con ID token (y el access log de API Gateway en CloudWatch)
- [ ] Venta PENDING → PROCESSED con correlationId; panel sin PENDING ni REJECTED
- [ ] DLQ con payload original y motivo; el pipeline sigue
- [ ] Duplicado: log de descarte y monto sin cambios
- [ ] Tardía dentro y fuera de gracia
- [ ] `docker node ls` y `docker service ps` antes y después del scale-out
- [ ] Topics con RF=2, ISR al detener y reiniciar kafka-2, lag antes y después
- [ ] Dashboard de Grafana
- [ ] Salida de `mvn test`
