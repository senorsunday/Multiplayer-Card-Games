# Per-seat connections through a Hub

A Match used to pick one table-wide play mode, so every human had to use the same transport. We now give each human Seat its own Seat Connection and route every Same-room and Remote Seat through the Hub (the Host's device), which validates each move and relays it to every other Seat. Mixed tables, such as two Players on the Hub's screen, one on the same Wi-Fi and one on the relay, need a single device that speaks every transport. A full mesh can't bridge a browser on the relay to a phone on Nearby.

## Considered Options

- **One transport per table (the old model).** This is simpler, but it can't mix connections, and that mixing is the point of the change.
- **Mesh across all Peers.** This is kept only as an optimisation when every Seat uses the same Live Connection. It can't span transports.

## Consequences

- The Hub is a single point of failure. Each Guest gets only a Seat View of its own Seat, so no Guest holds the deal. If the Hub's device drops during a Match, no Guest can take over, and the Match waits for that device to come back.
- The Host can change only where Guests can reach the next one: a mesh relay room, or a star relay room whose relay can move the host seat. In the lobby, a Host who hands over stays a Guest. One who merely drops is replaced by election and takes the lobby back on return, unless a Match has started meanwhile.
- During a Match, the Hub can hand the table to another seated Player in the app, but only while it is present and only when its Player asks. This shows that Player's device every hand and the rest of the deal, which the rule above otherwise forbids. We accept it because the alternative is ending the Match, and because the Hub already sees the same cards. The app warns the Host first, sends the table to the chosen device alone (end-to-end encrypted), and never does this on its own when the Host leaves.
- A handover replays the Match on the new device from its seed and moves, so both apps must agree on the result. The new device first rebuilds the table and answers with a fingerprint of what every Seat sees. The Hub lets go only if that matches its own. Everyone else follows the old Hub's signed handoff, so neither the relay nor a Guest can name a new Hub.
- A handover isn't offered on a mixed table, with browser Guests on the Hub's own Wi-Fi page, over Wi-Fi, Nearby, Bluetooth or USB, or while anyone at the table has an app too old to follow it. Those Guests couldn't reach the new Hub.
- Connection Switches apply only at the switching Seat's Safe Point and are logged. Until then, the Seat's current connection keeps playing it. From the switch until the new connection joins, the Seat is held (Turn Timer paused, no AI moves). A switch to a Turn-by-Turn Connection is refused in Real-Time and Simultaneous games.
- A Seat keeps its Player across Connection Switches: only the same Player's key gets the Seat's view on the new connection. Giving the Seat to someone else is a separate choice the Hub makes: releasing the Seat, or making a direct invite for it, since the Hub chooses who gets an invite and applies their answer itself.
- While an AI holds a Seat, the Hub refuses moves from that Seat's Player until the Seat is given back.
- A Match with no human Player connected becomes a Paused Match. It never continues with AI Players alone.
