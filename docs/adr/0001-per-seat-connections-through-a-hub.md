# Per-seat connections through a Hub

A Match used to pick one table-wide play mode, so every human had to use the same transport. We now give each human Seat its own Seat Connection and route every Same-room and Remote Seat through the Hub (the Host's device), which validates each move and relays it to every other Seat. Mixed tables, such as two Players on the Hub's screen, one on the same Wi-Fi and one on the relay, need a single device that speaks every transport. A full mesh can't bridge a browser on the relay to a phone on Nearby.

## Considered Options

- **One transport per table (the old model).** This is simpler, but it can't mix connections, and that mixing is the point of the change.
- **Mesh across all Peers.** This is kept only as an optimisation when every Seat uses the same Live Connection. It can't span transports.

## Consequences

- The Hub is a single point of failure. Each Guest gets only a Seat View of its own Seat, so no Guest holds the deal and none can take over a Match in progress. Host migration therefore applies only before a Match starts, and only where Guests can reach the next Host: a mesh relay room, or a star relay room whose relay can move the host seat. A Host who hands the lobby over stays a Guest. One who merely drops is replaced by election and takes the lobby back on return, unless a Match has started meanwhile. If the Hub's device drops during a Match, the Match waits for that device to come back.
- Connection Switches apply only at the switching Seat's Safe Point and are logged. Until then, the Seat's current connection keeps playing it. From the switch until the new connection joins, the Seat is held (Turn Timer paused, no AI moves). A switch to a Turn-by-Turn Connection is refused in Real-Time and Simultaneous games.
- A Seat keeps its Player across Connection Switches: only the same Player's key gets the Seat's view on the new connection. Giving the Seat to someone else is a separate choice the Hub makes: releasing the Seat, or making a direct invite for it, since the Hub chooses who gets an invite and applies their answer itself.
- While an AI holds a Seat, the Hub refuses moves from that Seat's Player until the Seat is given back.
- A Match with no human Player connected becomes a Paused Match. It never continues with AI Players alone.
