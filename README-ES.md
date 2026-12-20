# evm-funding-lab

English: [README-EN.md](README-EN.md). Notas de diseño: [README.md](README.md).

Lab de portafolio. Una API Java acepta un pedido de retiro, lo encola y un worker lo liquida con `LabVault` en **Sepolia** (chain id `11155111`).

No es un exchange, no custodia fondos de terceros y no opera en mainnet. No hay interfaz, ni autenticación, ni más de un riel.

Si faltan `ETH_RPC_URL`, `CHAIN_ID`, `SIGNER_PRIVATE_KEY` o `VAULT_ADDRESS`, o si `CHAIN_ID` es `0`, el worker sigue con el riel stub. En ese caso `tx_hash` es `stub:{id}`. Un chain id de mainnet aborta el arranque.

## Qué hace

1. `POST /withdrawals` persiste el pedido en Postgres como `accepted` y encola `uuid:1` en Redis. La respuesta no espera la transacción. Un alta responde `201`.
2. El worker reclama el intento, pasa la fila a `processing` y la liquida.
3. `GET /withdrawals/{id}` muestra el estado vigente: `accepted → processing → settled | failed`.

Postgres es la fuente de verdad del pedido. La cadena solo registra la liquidación.

| Pieza | En este host |
| --- | --- |
| API | `http://127.0.0.1:8080` (`PORT`) |
| Postgres y Redis | Nativos, el mismo host que `solana-funding-lab`. Esta unidad no los levanta |
| Proceso | systemd de usuario, unidad `evm-funding-lab.service` |
| Red | Sepolia, chain id `11155111`, o el stub |
| Token | `LabToken` (`LAB`, 18 decimales), minteado al `LabVault` por `scripts/deploy-testnet.sh` |

`amount` va en unidades base, como string entero positivo. Con 18 decimales, `"1000000000000000000"` es 1 LAB. `token` y `to` son `0x` más 40 hexadecimales. El hash on-chain es el keccak256 de la `Idempotency-Key` en UTF-8. El contrato no lo vuelve a hashear. `used[bytes32]` se marca antes de la transferencia, así que un segundo `withdraw` con el mismo hash revierte `AlreadyUsed`.

## Idempotencia

El cliente genera la `Idempotency-Key` (un UUID por pedido) y la repite si reintenta.

| Caso | Resultado |
| --- | --- |
| Primera vez, body válido | `201` y el recurso en `accepted` |
| Misma key y mismo body | `200` con el mismo `id` y el estado vigente. No hay segunda fila ni segunda transacción |
| Misma key y otro body | `422` `{"error":"idempotency key already used with a different body"}` |
| Sin key, o body inválido | `400` |
| `GET` de un id que no existe | `404` `{"error":"withdrawal not found"}` |

La key es global. Dos keys son dos retiros, aunque el monto, el token y el destino coincidan.

## Servicio

El JAR y la unidad siguen el mismo patrón que `solana-funding-lab`: `EnvironmentFile` con el `.env` local, `ExecStart` al artefacto construido, logs en el journal.

```bash
cd backend && ./mvnw -DskipTests package
cp deploy/evm-funding-lab.service ~/.config/systemd/user/
systemctl --user daemon-reload
systemctl --user enable --now evm-funding-lab.service
systemctl --user status evm-funding-lab.service
journalctl --user -u evm-funding-lab.service -f
```

El `.env` no se versiona. Los nombres están en `.env.example`. Postgres y Redis tienen que estar arriba antes que el servicio. Son unidades del sistema, no de este lab.

```sql
create user evm_funding with password 'elegir-una';
create database evm_funding_lab owner evm_funding;
```

Flyway aplica `withdrawals` al arrancar. Esa contraseña va en `DB_PASSWORD`.

## Demo

`scripts/smoke.sh` comprueba `/health`, el `201`, el replay `200`, el `422` y consulta hasta `settled`. Con el stub termina en `stub:{id}`. Con un hash real corre `cast tx` y `cast call used(bytes32)`.

```bash
export BASE=http://127.0.0.1:8080
export TOKEN=0x0000000000000000000000000000000000000001
export TO=0x0000000000000000000000000000000000000002
scripts/smoke.sh
```

En Sepolia, `TOKEN` es la dirección del token que imprime el deploy y `TO` es quien recibe. Primero el deploy, después el proceso apunta al vault:

```bash
set -a
source .env
set +a
scripts/deploy-testnet.sh
```

El script rechaza los chain id `1`, `10`, `56`, `137`, `8453`, `42161` y `43114`. Cuando imprime `token`, `vault` y `chain`, hay que cargar `VAULT_ADDRESS` y `CHAIN_ID` y reiniciar la unidad.

`cast keccak` de la key es el hash que queda en `used`. Para la cadena de prueba `idem-key-1` ese hash es `0x725f93d687ea9f7711becb4038efae6cf67dd0aac1f175edb3094663eb051c97`.

Desde este host no se mandó ninguna transacción a Sepolia. Sin RPC y sin firmante, el camino que corre es el stub.

## Mismo pedido, otro stack

`solana-funding-lab` es el mismo retiro en Solana devnet, ya demostrable en este host.

| | Este lab | `solana-funding-lab` |
| --- | --- | --- |
| HTTP | `POST` y `GET /withdrawals`, `GET /health` | Las mismas rutas |
| Estados | `accepted → processing → settled \| failed` | Los mismos |
| Idempotencia | `201`, replay `200`, conflicto `422`, sin key `400` | Los mismos códigos |
| Body | `amount`, `token`, `to` | `amount`, `mint`, `destination` |
| Campo de liquidación | `tx_hash` | `settlement_ref` |
| Mensaje de cola | `uuid:attempt`, el intento empieza en 1 | El mismo payload |
| Anti-replay | `LabVault.used[bytes32]`, keccak256 de la key en UTF-8 | Memo `sfl:` más el SHA-256 de la key |
| Red | Sepolia `11155111`, o el stub | Devnet |
| Proceso | Java 21, Spring Boot 3, systemd de usuario | Rust, systemd de usuario |
