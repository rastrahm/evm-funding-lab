# Casos de uso

Fuente de diseño: `parametros-proyecto.md`. Alcance v1: pipeline de retiro en un lab EVM. No es un exchange ni un custodio.

Los códigos y los tipos son los del código, no los que el spec dejó abiertos.

## Actores

| Actor | Tipo | Qué hace en v1 |
| --- | --- | --- |
| Solicitante | Persona o sistema externo | Pide un retiro y consulta su estado |
| Worker | Sistema | Saca `uuid:attempt` de Redis y lo liquida |
| Operador del lab | Persona | Arma el JAR, despliega el contrato de testnet y corre el smoke |
| LabVault | Contrato | Transfiere `LabToken` una sola vez por hash |
| RPC de testnet | Sistema externo | Acepta la tx y devuelve el recibo. Sepolia, chain id `11155111` |

## Diagrama

```mermaid
flowchart LR
    solicitante([Solicitante])
    operador([Operador del lab])
    worker([Worker])
    vault([LabVault])
    rpc([RPC Sepolia])

    uc01[UC-01 Solicitar retiro]
    uc02[UC-02 Consultar retiro]
    uc03[UC-03 Consultar salud]
    uc04[UC-04 Procesar retiro]
    uc05[UC-05 Liquidar en testnet]
    uc06[UC-06 Reintentar error transitorio]
    uc07[UC-07 Cerrar como failed]
    uc08[UC-08 Desplegar y demostrar el lab]

    solicitante --- uc01
    solicitante --- uc02
    solicitante --- uc03
    operador --- uc03
    operador --- uc08
    worker --- uc04
    uc04 -->|incluye| uc05
    uc06 -.->|extiende| uc04
    uc07 -.->|extiende| uc04
    uc05 --- vault
    uc05 --- rpc
    uc08 --- vault
```

## UC-01 Solicitar retiro

| | |
| --- | --- |
| Actor | Solicitante |
| Precondición | La API y Postgres responden |
| Disparador | `POST /withdrawals` |

**Flujo principal**

1. El solicitante envía `Idempotency-Key`, `amount`, `token` y `to`.
2. El sistema comprueba que la key no existe.
3. Persiste el pedido en `accepted` y encola `uuid:1`.
4. Responde `201` con ese `id`. `tx_hash` es null. No espera la transacción.

**Alternativas**

- **1a. Sin key.** Responde `400`. No hay fila ni mensaje.
- **1b. Body inválido.** Responde `400`. No hay fila.
- **2a. Misma key y mismo body.** Responde `200` con el mismo `id` y el estado vigente. No crea otro pedido ni encola.
- **2b. Misma key y body distinto.** Responde `422`. La fila existente queda igual.

**Postcondición del flujo principal.** Una fila `accepted` y un único mensaje `uuid:1` para esa key.

## UC-02 Consultar retiro

| | |
| --- | --- |
| Actor | Solicitante |
| Precondición | El solicitante conoce el `id` devuelto en UC-01 |
| Disparador | `GET /withdrawals/{id}` |

**Flujo principal**

1. El sistema lee la fila en Postgres.
2. Devuelve `id`, `amount`, `token`, `to`, `status` y `tx_hash`.
3. `tx_hash` trae valor cuando el estado es `settled`. Hasta entonces es null.

**Alternativa.** El id no es un UUID: `400`. No hay fila: `404` `withdrawal not found`.

**Postcondición.** Ninguna escritura. Este caso no liquida ni reencola.

## UC-03 Consultar salud

| | |
| --- | --- |
| Actores | Solicitante, operador del lab |
| Disparador | `GET /health` |

**Flujo principal.** La API responde `{"status":"up"}`. No lee retiros, no toca Redis y no llama a la RPC.

## UC-04 Procesar retiro

| | |
| --- | --- |
| Actor | Worker |
| Precondición | Hay un `uuid:attempt` en Redis. El intento 1 corresponde a un pedido `accepted` |
| Disparador | `WithdrawalWorkerRunner` entrega el mensaje |
| Incluye | UC-05 |

**Flujo principal**

1. El worker lee la fila. Si no existe, termina.
2. Si ya está `settled` o `failed`, termina sin llamar al riel.
3. `claimAttempt` la pasa a `processing` y fija `attempts` en el número del mensaje. Si el compare-and-set no gana, termina.
4. Ejecuta UC-05.
5. Si el puerto devuelve `Confirmed`, `markSettled` guarda `tx_hash`.

**Postcondición.** El pedido queda `settled`, o pasa a UC-06 o UC-07.

## UC-05 Liquidar en testnet

| | |
| --- | --- |
| Actor | Worker, a través de `SettlementPort` |
| Sistemas | `LabVault`, `LabToken`, RPC de Sepolia |
| Precondición | Pedido en `processing`. `CHAIN_ID` `11155111`, con RPC, clave y `VAULT_ADDRESS` |

**Flujo principal**

1. El adapter calcula `idempotencyHash` como keccak256 de la `Idempotency-Key` en UTF-8.
2. Si el token del pedido no es el del vault, devuelve `Definitive` y sigue UC-07.
3. Si `used[hash]` ya es verdadero, no transfiere de nuevo. Recupera el `tx_hash` del log `WithdrawalSettled` y devuelve `Confirmed`.
4. Si el hash está libre, llama `withdraw(to, amount, idempotencyHash)`. El vault marca el hash y después transfiere.
5. El adapter devuelve `Confirmed` y el `tx_hash`.

**Alternativa.** Falta alguna de las cuatro piezas de chain, o `CHAIN_ID` es `0`. El puerto es `StubSettlement` y confirma `stub:{id}` sin RPC. Un chain id de mainnet no llega a este caso: el proceso no arranca.

**Postcondición.** Como mucho una transferencia para esa key.

## UC-06 Reintentar error transitorio

| | |
| --- | --- |
| Actor | Worker |
| Relación | Extiende UC-04 |
| Disparador | `SettlementResult.Transient` con `attempt` menor que 3 |

**Flujo.** Encola `uuid:` más el intento siguiente. No abre otro pedido ni otro hash. `attempts` ya quedó en el valor de este intento por el `claimAttempt`.

**Postcondición.** La fila sigue en `processing`. Sigue habiendo una sola key.

## UC-07 Cerrar como failed

| | |
| --- | --- |
| Actor | Worker |
| Relación | Extiende UC-04 |
| Disparador | `SettlementResult.Definitive`, o un transitorio con `attempt` igual a 3 |

**Flujo.** `markFailed` deja la fila en `failed`. No encola de nuevo. `tx_hash` sigue null.

**Postcondición.** El pedido queda terminal.

## UC-08 Desplegar y demostrar el lab

| | |
| --- | --- |
| Actor | Operador del lab |
| Precondición | El JAR, la unidad `deploy/evm-funding-lab.service`, `scripts/deploy-testnet.sh` y `scripts/smoke.sh` están en el repo. Postgres y Redis nativos están arriba |

**Flujo principal**

1. Crea el rol `evm_funding` y la base `evm_funding_lab`. Flyway aplica `withdrawals` al arrancar.
2. Con `ETH_RPC_URL` y `SIGNER_PRIVATE_KEY`, corre `scripts/deploy-testnet.sh`. Carga `VAULT_ADDRESS` y `CHAIN_ID` en el `.env`.
3. Publica el JAR con la unidad de usuario.
4. Corre `scripts/smoke.sh`: `/health`, el `201`, el replay `200`, el `422` y el `GET` hasta `settled`. Con un hash real, el script sigue con `cast`.

**Alternativa.** Sin RPC o sin clave, el mismo smoke termina en `settled` con `stub:{id}`. El README lo dice. No se presenta como mainnet ni como custodia de clientes. El deploy de Sepolia todavía no se ejecutó en este host: faltan la clave y la RPC.

## Trazabilidad

| Caso | Contrato HTTP o pieza | Estado que deja |
| --- | --- | --- |
| UC-01 | `POST /withdrawals` | `accepted`, o sin fila |
| UC-02 | `GET /withdrawals/{id}` | Sin cambio |
| UC-03 | `GET /health` | Sin cambio |
| UC-04 + UC-05 | Worker, `SettlementPort`, `LabVault.withdraw` | `settled` + `tx_hash` |
| UC-06 | Worker + Redis | `processing`, próximo `uuid:attempt` |
| UC-07 | Worker + Postgres | `failed`, `tx_hash` null |
| UC-08 | JAR, systemd, Foundry, `scripts/` | Demo en Sepolia, o stub documentado |

## Fuera de estos casos

Mainnet, custodia real, KYC, UI, OAuth, Kafka, multi-tenant, account abstraction, bridge cross-chain y cualquier riel que no sea este EVM de lab. Solana y el multi-riel viven en `solana-funding-lab` y `pasarela`.
