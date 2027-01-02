# Relay server

This small Go server connects players who share a room code. It passes messages between devices in a room and knows nothing about card games. Rooms live in memory, so there is no database, and restarting the server ends every room.

Game messages are encrypted before they reach the relay. It does see IP addresses, room codes and player IDs, plus the host's name and game when a room is listed publicly. See [privacy and fair play](../docs/multiplayer.md#privacy-and-fair-play).

## Run it locally

You need Go 1.24 or newer. There are no other dependencies.

```bash
cd signaling-server
PORT=8090 ALLOWED_ORIGINS=http://localhost:8080 go run .
curl http://localhost:8090/healthz
```

Then set the relay address in the game's settings to `ws://localhost:8090/ws`.

- **Browser:** `ALLOWED_ORIGINS` must match the address in your browser's address bar exactly, including the port.
- **Android:** the app allows unencrypted relays only on the device itself. Run `adb reverse tcp:8090 tcp:8090`, so that `localhost` on the phone reaches your computer.

Run the tests with `go test -race -v ./...`.

## Configuration

Every setting is an environment variable, and all are optional.

| Variable | Default | Purpose |
| :--- | :--- | :--- |
| `PORT` | `8080` | Port to listen on |
| `ALLOWED_ORIGINS` | `https://senorsunday.github.io` | Websites that may connect, separated by commas. Setting it replaces the default. Wildcards are ignored. Android sends no origin, so it isn't affected. |
| `MAX_ROOMS` | `2000` | Rooms open at once |
| `MAX_CONNS` | `4096` | Connections open at once |
| `MAX_CONNS_PER_IP` | `64` | Connections open at once from one IP address |
| `METRICS_TOKEN` | none | When set, `/metrics` requires `Authorization: Bearer <token>`. **Without it, `/metrics` is public.** |
| `TRUST_FLY_CLIENT_IP` | on when running on Fly.io | Read the client's address from `Fly-Client-IP` |
| `TRUST_X_FORWARDED_FOR` | `false` | Read the client's address from the last entry of `X-Forwarded-For`. Turn this on only behind exactly one proxy you trust. |
| `STUN_URLS` | two Google STUN servers | Servers returned by `/ice-servers`, separated by commas |
| `TURN_URL` | none | TURN server returned by `/ice-servers`. It is included only with one of the next two settings. |
| `TURN_SHARED_SECRET` | none | Creates short-lived TURN credentials |
| `TURN_CREDENTIAL_TTL_SECONDS` | `3600` | Lifetime of those credentials, from 60 to 86400 |
| `ALLOW_PUBLIC_STATIC_TURN` | `false` | Gives everyone the fixed `TURN_USERNAME` and `TURN_CREDENTIAL`. Prefer the shared secret. |

The game doesn't use TURN for any connection yet, so you can leave those settings out.

## Endpoints

| Path | Returns |
| :--- | :--- |
| `GET /healthz` | Status and the number of open rooms |
| `GET /rooms` | Up to 200 public rooms that have space and whose host is connected. Rooms are private unless the host lists them. |
| `GET /ice-servers` | STUN and TURN servers |
| `GET /metrics` | Usage counters |
| `/ws` | The WebSocket that players connect to |

## Protocol

Clients exchange JSON text messages over `/ws`. The first message must create or join a room.

```mermaid
sequenceDiagram
    participant H as Host
    participant R as Relay
    participant G as Guest
    H->>R: create_room (peerId, topology)
    R-->>H: room_created (room, hostToken)
    Note over H,G: The host shares the room code
    G->>R: join_room (room, peerId)
    R-->>G: room_joined (peers, hostId)
    R-->>H: peer_joined (peerId)
    H->>R: relay (target, payload)
    R-->>G: relay (peerId, payload)
    H->>R: transfer_host (target)
    R-->>G: host_changed (hostId, hostToken)
    R-->>H: host_changed (hostId)
    G--xR: connection drops
    R-->>H: peer_left (peerId)
```

- **Topology** decides who can talk to whom. In a `mesh` room everyone reaches everyone. In a `star` room guests reach only the host. The default is `mesh`.
- **`relay`** carries an encrypted payload to `target`, or to everyone the sender can reach when there is no target.
- **`hostToken`** is a secret given only to the host, who sends it with `join_room` to reclaim the room after a dropped connection. The relay keeps a place free for them.
- **Coming back** under a `peerId` that is still in the room works once the relay finds that the older connection no longer answers. That takes up to 5 seconds. While the older connection does answer, the relay refuses the new one, unless a guest's older connection never sent a valid proof. A guest's `join_room` needs a `proof` for this: the signature, in hex, of `MCG-PLACE-V1|<room>|<peerId>` with the Ed25519 key whose public half is the `peerId`. A host needs the `hostToken`.
- **`transfer_host`** makes another device in the room its host. Only the current host can send it. Everyone gets `host_changed`, and only the new host's copy has a new `hostToken`; the old token stops working.
- **`error`** reports a refused message and says why.

The full message is `SignalEnvelope` in [`server.go`](server.go).

### Limits

| Limit | Value |
| :--- | :--- |
| Devices in a room | 2 to 32 |
| Message size | 256 KiB |
| Room lifetime | 60 minutes after its last activity |
| Empty room | Kept for 2 minutes, so players can reconnect |
| Time to create or join a room after connecting | 30 seconds |
| New connections and requests per IP address | Bursts of 60, then 20 a second |
| Messages per IP address | Bursts of 120, then 40 a second |

## Deploy

**Run exactly one instance.** Rooms aren't shared between instances, so two players sent to different ones can't meet.

### Fly.io

[`fly.toml`](fly.toml) configures the public relay. For your own, change `app` to a name you own, set `primary_region` to a [region](https://docs.fly.io/reference/regions) near your players and set your allowed websites, then deploy from this folder:

```bash
fly apps create <your-app-name>
fly secrets set ALLOWED_ORIGINS=https://example.com METRICS_TOKEN=<random-value>
fly deploy --ha=false
```

`--ha=false` stops Fly.io from creating a second machine. Run `fly machine list` afterwards to check that there is only one, and that its region matches `primary_region`. Fly.io keeps a machine running only in the primary region. Anywhere else, it stops the relay when nobody is connected, which ends every room.

CI deploys the public relay when a server change reaches `main`, after the tests pass. **Each deploy closes every open room**, so changes to only tests or Markdown files don't deploy. To retry a deploy, open **Actions → Signaling Server CI & Deploy → Run workflow** on `main`.

CI needs a repository secret named `FLY_API_TOKEN`. Create the token from this folder, and save the whole output, including `FlyV1`, under **Settings → Secrets and variables → Actions**:

```bash
fly tokens create deploy --name "GitHub Actions" --expiry 8760h
```

The token can manage only this app and expires after a year.

### Docker

```bash
docker build -t card-games-relay .
docker run -p 8080:8080 -e ALLOWED_ORIGINS=https://example.com card-games-relay
```

Put it behind a proxy that provides HTTPS, because the apps accept only `wss://` addresses for anything other than `localhost`.
