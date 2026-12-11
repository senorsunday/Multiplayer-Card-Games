# Per-seat connections through a Hub

A Match used to pick one table-wide play mode, so every human had to use the same transport. We now give each human Seat its own Seat Connection and route every Same-room and Remote Seat through the Hub (the Host's device), which validates each move and relays it to every other Seat. Mixed tables, such as two Players on the Hub's screen, one on the same Wi-Fi and one on the relay, need a single device that speaks every transport. A full mesh can't bridge a browser on the relay to a phone on Nearby.

## Considered Options

- **One transport per table (the old model).** This is simpler, but it can't mix connections, and that mixing is the point of the change.
- **Mesh across all Peers.** This is kept only as an optimisation when every Seat uses the same Live Connection. It can't span transports.

## Consequences

- The Hub is a single point of failure. The existing Host migration covers single-connection tables only: it does not yet rebuild a mixed table's per-Seat transports on the new Host, so a mixed table ends if the Hub's device drops.
- Connection Switches apply only at the switching Seat's Safe Point and are logged. The Seat is held (Turn Timer paused, no AI moves) during the switch. A switch to a Turn-by-Turn Connection is refused in Real-Time and Simultaneous games.
- A Match with no human Player connected becomes a Paused Match. It never continues with AI Players alone.
