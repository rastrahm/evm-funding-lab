# Parámetros de creación — evm-funding-lab

> Spec previo al scaffold. **No es el código del proyecto.**  
> Caso de uso: **retiro crypto / funding** (aceptar → encolar → liquidar on-chain).  
> Hermano de `solana-funding-lab`: mismo producto mental, stack **Java + Solidity (EVM)**.  
> Contrato off-chain alineado a `nest-settlement-lab` (idempotencia + worker + estados).

---

## Identidad

| Campo | Valor |
| --- | --- |
| **Nombre repo / carpeta** | `evm-funding-lab` |
| **Ubicación** | `/home/rolando/Programacion/Solidity/evm-funding-lab` |
| **Tipo** | Lab de portafolio hosteable (no exchange, no custodio de producción) |
| **Idioma código / commits** | Inglés |
| **Docs** | ES (+ EN si se publica) |
| **Licencia sugerida** | MIT |

---

## Problema que resuelve (caso práctico)

Usuario o sistema pide **fondear / retirar** valor en una red EVM de lab (Sepolia u otra testnet).

1. La API Java **acepta** el pedido (`accepted`) con `Idempotency-Key`.
2. Un **worker** lo procesa async (no bloquea al cliente en el `eth_sendRawTransaction`).
3. La liquidación llama a un **contrato Solidity** (vault / dispenser de lab) o transfiere ERC-20 de tesorería de lab.
4. Transient → reintentos acotados; definitivo → `failed`.
5. Misma key → un solo pedido y **una sola** liquidación on-chain.

Analogía de producto: withdraw/deposit en un exchange o wallet — acá solo el **pipeline backend Java + contrato EVM de lab**.

---

## Stack (fijo para v1)

| Capa | Tecnología |
| --- | --- |
| API HTTP | Java 21 · Spring Boot 3 (Web) |
| Persistencia | PostgreSQL · Spring Data JDBC (JDBC simple; JPA solo si hace falta) |
| Cola / worker | Redis (listener Spring, o cola propia) |
| On-chain | Solidity `0.8.24` · Foundry · **testnet only** (Sepolia u otra documentada) |
| Cliente chain | web3j o equivalente desde el worker Java |
| Deploy server | JAR + systemd · Postgres/Redis nativos |
| Tests | Mínimos: API idempotencia + contrato Foundry + un smoke de no doble settle |

Los controllers son el borde Spring. La idempotencia, el pedido y el puerto de liquidación quedan en Java puro.

**Fuera de v1:** UI, OAuth, bridge cross-chain, mainnet, Kafka, multi-tenant, account abstraction completa.

---

## Contrato HTTP (mismo espíritu que Nest / Solana lab)

| Método | Ruta | Notas |
| --- | --- | --- |
| `POST` | `/withdrawals` | Header `Idempotency-Key`; body: amount, token, `to` (address) |
| `GET` | `/withdrawals/:id` | Estado actual |
| `GET` | `/health` | Liveness |

Recurso de dominio v1: **`/withdrawals`** (mismo nombre que el lab Solana, para comparar stacks).

### Estados

`accepted → processing → settled | failed`

### Reglas de idempotencia

| Caso | Resultado |
| --- | --- |
| Misma key + mismo body | Mismo `id` / cuerpo |
| Misma key + body distinto | `422` |
| Sin key | `400` |

---

## On-chain (parámetros)

| Campo | Valor |
| --- | --- |
| Red | **Testnet** (Sepolia u otra; documentar chainId) |
| Token | ERC-20 de lab (deploy propio) o faucet token documentado |
| Contrato lab | Vault/dispenser mínimo: `withdraw(to, amount, idempotencyHash)` o transfer desde treasury controlada por el backend |
| Fuente de verdad off-chain | Postgres (pedido + status + `tx_hash` cuando settled) |
| Anti replay on-chain | `idempotencyHash` / mapping `used[bytes32]` en el contrato |
| Honestidad CV | Siempre: **testnet / lab**, no mainnet ni fondos de clientes |

Referencia de estilo de docs/contratos: `evm-smart-contracts-suite` (Foundry, pares README ES/EN). No meter este lab dentro del suite numerado hasta que exista código; vive en carpeta propia.

---

## Alcance v1 (done)

- [ ] API Spring + Postgres + worker + adapter EVM
- [ ] Contrato Foundry con anti-replay por hash de idempotencia
- [ ] Idempotencia HTTP + no doble settle
- [ ] Deploy JAR en el server
- [ ] Checklist curl + `cast`/script contra testnet
- [ ] README honesto

### Criterio de done

**El servicio Java vive en el server y se puede demostrar un withdrawal `accepted → settled` con `tx_hash` en testnet (o stub documentado si la RPC falla).**

---

## Fuera de alcance explícito

- Mainnet / custodia real
- KYC / MiCA productizado
- UI
- Multi-rail o Solana en este repo (eso es `solana-funding-lab` / `pasarela`)
- Plan TDD de muchas fases como único motor

---

## Relación con otros repos

| Repo | Rol |
| --- | --- |
| `solana-funding-lab` | Mismo caso de uso; Rust + Solana |
| `nest-settlement-lab` | Mismo contrato off-chain; Nest + mock rail |
| `pasarela` | Multi-rail Rust más grande |
| `evm-smart-contracts-suite` | Referencia de estilo Foundry / docs; no mezclar sin decisión explícita |

---

## Estructura sugerida al crear el repo

```
evm-funding-lab/
├── parametros-proyecto.md     # este archivo
├── README.md
├── README-EN.md
├── README-ES.md
├── backend/                   # Spring Boot
│   ├── pom.xml o build.gradle.kts
│   └── src/main/java/...
├── contracts/                 # Foundry
│   ├── foundry.toml
│   ├── src/
│   └── test/
└── scripts/                   # deploy testnet + smoke curl
```

---

## Fases ligeras (solo guía)

| Fase | Entrega | Autorización |
| --- | --- | --- |
| 0 | Skeleton Spring + health + schema `withdrawals` | pedir explícita |
| 1 | POST/GET + idempotencia (sin chain) | pedir explícita |
| 2 | Worker + estados + riel stub | pedir explícita |
| 3 | Contrato Foundry + adapter Java testnet | pedir explícita |
| 4 | Deploy server + README demo | pedir explícita |

Cada fase requiere verbo claro del usuario antes de implementar.

---

## Orden de trabajo recomendado (portfolio)

1. Primero **`solana-funding-lab`** (Rust + Solana) hasta demo hosteada.  
2. Después **`evm-funding-lab`** (Java + Solidity) reutilizando el mismo contrato HTTP/estados.  
Así el storyline es: *mismo problema de funding/withdraw, dos stacks*.

---

## Notas de portfolio / LinkedIn

- Encaje: Java backend payments/crypto, Solidity, withdraw/funding async.
- No afirmar mainnet ni exchange en producción.
- Comparar explícitamente con el lab Solana cuando ambos estén vivos.
