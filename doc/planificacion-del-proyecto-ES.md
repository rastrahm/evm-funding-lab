# Planificación del proyecto

Fuente: `parametros-proyecto.md`.

Este archivo no ejecuta fases. Las fases 0 a 4 ya están en el árbol, cada una después de un verbo explícito. Los parámetros que el spec dejó abiertos quedaron cerrados en el código y se listan abajo.

## Objetivo

Un lab hosteable que demuestra un retiro EVM:

`accepted → processing → settled`, con `tx_hash` en Sepolia (chain id `11155111`).

Si faltan la RPC, el chain id, la clave o el vault, el mismo criterio acepta el stub. `tx_hash` es entonces `stub:{id}`. El README dice que es testnet de laboratorio: no es mainnet ni un exchange.

El contrato HTTP y los estados coinciden con `solana-funding-lab` y con el off-chain de `nest-settlement-lab`.

## Alcance v1

| Entra | No entra |
| --- | --- |
| API Java 21 + Spring Boot 3 | UI, OAuth, KYC |
| Postgres como fuente de verdad | Kafka, multi-tenant |
| Redis y un worker propio | Mainnet y custodia real |
| Idempotencia HTTP y una sola liquidación | Bridge, account abstraction completa |
| `LabVault` y `LabToken` en Foundry `0.8.24`, con `used[bytes32]` | Mezclar este repo con `evm-smart-contracts-suite` |
| JAR, unidad systemd de usuario, Postgres y Redis nativos, checklist y README | Solana dentro de este repo |

Idioma del código y de los commits: inglés. Documentación: pares `-ES` y `-EN`.

## Parámetros cerrados

| Parámetro | Cierre | Valor en el código |
| --- | --- | --- |
| Build | Fase 0 | Maven, `backend/pom.xml`, Spring Boot `3.5.16` |
| Acceso a Postgres | Fase 0 | Spring Data JDBC, SQL en `PgWithdrawalStore`, Flyway `V1__create_withdrawals.sql` |
| Cola | Fase 2 | Redis, lista `evm-funding-lab:withdrawals`, consumo propio con `BLPOP`. El mensaje es `uuid:attempt` |
| Tope de reintentos | Fase 2 | 3. Transitorio reencola el intento siguiente. Definitivo, o el intento 3, pasa a `failed` |
| Red y `chainId` | Fase 3 | Sepolia, `11155111`. Chain id `0` o configuración incompleta deja el stub. Mainnet aborta el arranque |
| Token | Fase 3 | `LabToken`, símbolo `LAB`, 18 decimales, minteado al vault |
| Cliente chain | Fase 3 | web3j `4.14.0` |
| Alta HTTP | Fase 1 | `201` al crear, `200` en el replay |
| Licencia | Sigue abierta | No se publicó una licencia. El spec solo sugiere MIT |

## Estructura

```
evm-funding-lab/
├── parametros-proyecto.md
├── README.md
├── README-EN.md
├── README-ES.md
├── .env.example
├── deploy/evm-funding-lab.service
├── doc/
├── backend/
├── contracts/
└── scripts/
```

## Fases

```mermaid
flowchart LR
    f0[Fase 0 Skeleton] --> f1[Fase 1 HTTP e idempotencia]
    f1 --> f2[Fase 2 Worker y stub]
    f0 --> c[Contrato Foundry]
    c --> f3[Fase 3 Adapter testnet]
    f2 --> f3
    f3 --> f4[Fase 4 Server y README]
```

| Fase | Entrega en el árbol | Lista cuando |
| --- | --- | --- |
| 0 | Spring Boot, `GET /health`, schema `withdrawals` | El proceso levanta, `/health` responde `{"status":"up"}` y Flyway creó la tabla |
| 1 | `POST /withdrawals`, `GET /withdrawals/{id}` | Misma key y mismo body: `200` y el mismo `id`. Body distinto: `422`. Sin key: `400` |
| 2 | Worker, estados y `StubSettlement` | `accepted → processing → settled \| failed` sin RPC. Un reintento no liquida dos veces |
| 3 | `LabVault`, `LabToken` y `EvmSettlementAdapter` | El contrato rechaza el segundo `withdraw` del mismo hash. Sin RPC queda el stub |
| 4 | JAR, unidad systemd, `scripts/`, README | Se puede mostrar `accepted → settled` con `tx_hash`, o el stub |

### Fase 0 — Skeleton

Hecho. Java 21, Spring Boot 3, controllers finos, Postgres nativo, tabla con key única, hash del body, `amount`, `token`, `to`, estado, `tx_hash` vacío, intentos y marcas de tiempo.

### Fase 1 — HTTP e idempotencia

Hecho. `201` / `200` / `422` / `400`. El evaluador compara hashes del body. Tests de API, incluido el alta concurrente.

### Fase 2 — Worker y stub

Hecho. Hilo propio, no un listener de Spring. Tope 3. El stub confirma `stub:{id}`. Test de que ocho jobs concurrentes llaman al riel una vez.

### Fase 3 — Contrato y testnet

Hecho en el repo. Foundry `0.8.24`, `used[bytes32]` antes del `transfer`, cuatro tests de Foundry. El adapter recupera el `tx_hash` si el hash ya estaba usado. No se mandó una transacción a Sepolia: faltan clave y RPC, así que el camino activo es el stub.

### Fase 4 — Server y demo

Hecho como artefactos. `backend/target/backend-0.1.0-SNAPSHOT.jar`, `deploy/evm-funding-lab.service`, `scripts/deploy-testnet.sh` y `scripts/smoke.sh`. La unidad no está habilitada en este host. Postgres pide contraseña y el rol `evm_funding` todavía hay que crearlo. El README compara con `solana-funding-lab` porque ese lab ya se puede mostrar en el mismo host.

## Hitos

| Hito | Evidencia |
| --- | --- |
| H0 | `/health` y schema Flyway, cubiertos por test |
| H1 | `201`, `200` y `422` cubiertos por test |
| H2 | Corrida stub y test de no doble settle |
| H3 | Cuatro tests Foundry de `used`. `tx_hash` real de Sepolia no se emitió; el stub está escrito |
| H4 | Unidad, scripts y README que no afirman mainnet. La demo en el server queda para cuando existan el rol y, si se quiere un hash real, la RPC |

## Riesgos

| Riesgo | Efecto | Qué hizo el código |
| --- | --- | --- |
| RPC de testnet inestable | No hay `tx_hash` real | Stub si falta configuración |
| Reintento después de una tx minada | Segunda transferencia | `used[bytes32]` y, si revierte `AlreadyUsed`, el adapter recupera el log |
| Key repetida con otro body | Dos liquidaciones | `422` antes de encolar |
| Clave o `.env` en git | Secreto publicado | `.gitignore` de env, PEM y broadcasts de Anvil `31337` |
| Presentar el lab como custodia | El README miente el alcance | Textos fijos: testnet / lab |

## Orden de portfolio

`solana-funding-lab` ya es demostrable en este host. Este repo reutiliza el mismo recurso `/withdrawals` y los mismos estados. La comparación está en el README.

## Criterio de done global

El servicio puede demostrar un withdrawal `accepted → settled` con `tx_hash` en Sepolia, o un stub documentado si la RPC no está. Los artefactos están. La unidad de usuario no se habilitó y no hubo broadcast.

## Documentación

| Español | English |
| --- | --- |
| [diagrama-de-clases-ES.md](diagrama-de-clases-ES.md) | [diagrama-de-clases-EN.md](diagrama-de-clases-EN.md) |
| [diagrama-de-flujo-ES.md](diagrama-de-flujo-ES.md) | [diagrama-de-flujo-EN.md](diagrama-de-flujo-EN.md) |
| [flujograma-ES.md](flujograma-ES.md) | [flujograma-EN.md](flujograma-EN.md) |
| [casos-de-uso-ES.md](casos-de-uso-ES.md) | [casos-de-uso-EN.md](casos-de-uso-EN.md) |
| [planificacion-del-proyecto-ES.md](planificacion-del-proyecto-ES.md) | [planificacion-del-proyecto-EN.md](planificacion-del-proyecto-EN.md) |
