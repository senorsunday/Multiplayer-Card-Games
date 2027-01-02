package main

import (
	"crypto/ed25519"
	"encoding/hex"
	"strings"
	"sync"
	"testing"
	"time"
)

// goneQuiet is a server on which a socket that says nothing is looked into at once.
func goneQuiet() *SignalingServer {
	srv := NewSignalingServer(time.Minute)
	srv.aliveWithin = 0
	srv.probeTimeout = 300 * time.Millisecond
	return srv
}

func openRoom(t *testing.T, addr, topology string) (*wsConn, SignalEnvelope) {
	t.Helper()
	host := dial(t, addr)
	sendJSON(t, host, SignalEnvelope{Type: "create_room", PeerID: "host", Topology: topology})
	return host, readJSON(t, host)
}

func join(t *testing.T, addr, room, peerID, token string) (*wsConn, SignalEnvelope) {
	t.Helper()
	c := dial(t, addr)
	sendJSON(t, c, SignalEnvelope{Type: "join_room", Room: room, PeerID: peerID, HostToken: token})
	return c, readJSON(t, c)
}

// player is a guest with a peer ID of its own, as the game's clients make them.
type player struct {
	id  string
	key ed25519.PrivateKey
}

func newPlayer(t *testing.T) player {
	t.Helper()
	public, private, err := ed25519.GenerateKey(nil)
	if err != nil {
		t.Fatal(err)
	}
	return player{hex.EncodeToString(public), private}
}

func (p player) proof(room string) string {
	return hex.EncodeToString(ed25519.Sign(p.key, []byte("MCG-PLACE-V1|"+room+"|"+p.id)))
}

func joinWithProof(t *testing.T, addr, room, peerID, proof string) (*wsConn, SignalEnvelope) {
	t.Helper()
	c := dial(t, addr)
	sendJSON(t, c, SignalEnvelope{Type: "join_room", Room: room, PeerID: peerID, Proof: proof})
	return c, readJSON(t, c)
}

// The proof that the core module's test makes with the same key (RFC 8032's first test vector).
func TestAProofFromTheGamesClientsIsAccepted(t *testing.T) {
	const peerID = "d75a980182b10ab7d54bfed3c964073a0ee172f3daa62325af021a68f707511a"
	const proof = "526ab877fb316c0564bebe704a6835a0eb9b27496c2993f2f552a02ed6bbd18b4e8bdd7ecb9d60fdfaea23ebbd37f23036dc3b54fd6dbaca95e96ace73558304"
	if !provesPeerID("ABC234", peerID, proof) {
		t.Fatal("expected the client's proof to be accepted")
	}
	for _, other := range []string{"", "00", strings.Repeat("0", len(proof)), proof[:len(proof)-2] + "zz"} {
		if provesPeerID("ABC234", peerID, other) {
			t.Fatalf("expected %q to be refused", other)
		}
	}
	if provesPeerID("ABC235", peerID, proof) || provesPeerID("ABC234", newPlayer(t).id, proof) || provesPeerID("ABC234", "guest", proof) {
		t.Fatal("expected the proof to count for its own room and peer ID alone")
	}
}

// Everyone in a room knows the others' peer IDs, which mustn't be enough to push a quiet player out.
func TestNobodyElseTakesAQuietPlayersPlace(t *testing.T) {
	_, addr := serve(t, goneQuiet())
	_, created := openRoom(t, addr, TopologyStar)
	guest, other := newPlayer(t), newPlayer(t)
	_, _ = joinWithProof(t, addr, created.Room, guest.id, guest.proof(created.Room))
	for name, proof := range map[string]string{"none": "", "another player's": other.proof(created.Room), "another room's": guest.proof("ABC234")} {
		if _, got := joinWithProof(t, addr, created.Room, guest.id, proof); got.Error != errPeerActive {
			t.Fatalf("%s proof: expected to be refused, got %+v", name, got)
		}
	}
	if _, got := joinWithProof(t, addr, created.Room, guest.id, guest.proof(created.Room)); got.Type != "room_joined" {
		t.Fatalf("expected the player back in the room, got %+v", got)
	}
}

// While a player is away, somebody else can join under their peer ID. They can do nothing with it, and the
// player gets their place back even though that socket answers.
func TestAPlayerGetsTheirPlaceBackFromSomeoneWhoNeverProvedIt(t *testing.T) {
	_, addr := serve(t, NewSignalingServer(time.Minute))
	host, created := openRoom(t, addr, TopologyStar)
	guest := newPlayer(t)
	squatter, got := join(t, addr, created.Room, guest.id, "")
	if got.Type != "room_joined" {
		t.Fatalf("expected an older app without a proof to get in, got %+v", got)
	}
	gone := make(chan struct{})
	go func() {
		defer close(gone)
		for {
			if _, err := squatter.ReadText(MaxMessageBytes); err != nil {
				return
			}
		}
	}()
	owner, back := joinWithProof(t, addr, created.Room, guest.id, guest.proof(created.Room))
	if back.Type != "room_joined" {
		t.Fatalf("expected the player back in the room, got %+v", back)
	}
	<-gone
	for _, want := range []string{"peer_joined", "peer_left", "peer_joined"} {
		if got := readJSON(t, host); got.Type != want || got.PeerID != guest.id {
			t.Fatalf("expected %s, got %+v", want, got)
		}
	}
	go func() { _, _ = owner.ReadText(MaxMessageBytes) }()
	// Not the other way round, and not from the player's own live connection either.
	for _, proof := range []string{"", guest.proof(created.Room)} {
		if _, got := joinWithProof(t, addr, created.Room, guest.id, proof); got.Error != errPeerActive {
			t.Fatalf("expected the owner to keep the place, got %+v", got)
		}
	}
}

// What a socket proved counts for the peer ID it was signed for, in the room it was signed for.
func TestAProofDoesntOutliveThePeerIDItWasFor(t *testing.T) {
	srv := NewSignalingServer(time.Minute)
	_, addr := serve(t, srv)
	_, created := openRoom(t, addr, TopologyMesh)
	guest, victim := newPlayer(t), newPlayer(t)
	proven := func(room, id string) bool {
		srv.mu.Lock()
		defer srv.mu.Unlock()
		return srv.rooms[room].peers[id].provenID
	}
	c, _ := joinWithProof(t, addr, created.Room, guest.id, guest.proof(created.Room))
	ask := func(env SignalEnvelope, answer string) SignalEnvelope {
		t.Helper()
		sendJSON(t, c, env)
		for {
			if got := readJSON(t, c); got.Type == answer {
				return got
			}
		}
	}
	ask(SignalEnvelope{Type: "join_room", Room: created.Room, PeerID: guest.id}, "room_joined")
	if !proven(created.Room, guest.id) {
		t.Fatal("expected a player who joins again on the same socket to stay proven")
	}
	ask(SignalEnvelope{Type: "join_room", Room: created.Room, PeerID: victim.id}, "room_joined")
	if proven(created.Room, victim.id) {
		t.Fatal("expected another peer ID to need its own proof")
	}
	ask(SignalEnvelope{Type: "join_room", Room: created.Room, PeerID: guest.id, Proof: guest.proof(created.Room)}, "room_joined")
	own := ask(SignalEnvelope{Type: "create_room", PeerID: victim.id}, "room_created")
	if proven(own.Room, victim.id) {
		t.Fatal("expected the host of a new room not to count as proven")
	}
}

func TestSecretsInARelayedMessageStayWithTheRelay(t *testing.T) {
	_, addr := serve(t, NewSignalingServer(time.Minute))
	host, created := openRoom(t, addr, TopologyStar)
	guest := newPlayer(t)
	c, _ := joinWithProof(t, addr, created.Room, guest.id, guest.proof(created.Room))
	sendJSON(t, c, SignalEnvelope{Type: "relay", HostToken: "token", Proof: guest.proof(created.Room), Payload: []byte(`{"a":1}`)})
	for {
		got := readJSON(t, host)
		if got.Type != "relay" {
			continue
		}
		if got.HostToken != "" || got.Proof != "" || string(got.Payload) != `{"a":1}` {
			t.Fatalf("expected the payload alone, got %+v", got)
		}
		return
	}
}

// A phone that switches from Wi-Fi to mobile data can't close its old socket, and the relay hears nothing of it.
func TestAPlayerWhosePhoneChangedNetworkGetsBackIn(t *testing.T) {
	_, addr := serve(t, goneQuiet())
	guest := newPlayer(t)
	host, created := openRoom(t, addr, TopologyMesh)
	// Nobody reads this socket any more, so it answers no Ping.
	_, _ = joinWithProof(t, addr, created.Room, guest.id, guest.proof(created.Room))
	if got := readJSON(t, host); got.Type != "peer_joined" {
		t.Fatalf("expected peer_joined, got %+v", got)
	}
	_, back := joinWithProof(t, addr, created.Room, guest.id, guest.proof(created.Room))
	if back.Type != "room_joined" {
		t.Fatalf("expected the player back in the room, got %+v", back)
	}
	for _, want := range []string{"peer_left", "peer_joined"} {
		if got := readJSON(t, host); got.Type != want || got.PeerID != guest.id {
			t.Fatalf("expected %s for the guest, got %+v", want, got)
		}
	}
	// The old socket is gone by now, and that is no second departure.
	time.Sleep(50 * time.Millisecond)
	_, _ = join(t, addr, created.Room, "other", "")
	if got := readJSON(t, host); got.Type != "peer_joined" || got.PeerID != "other" {
		t.Fatalf("expected nothing more about the guest, got %+v", got)
	}
}

func TestAPlayerWhoIsStillThereKeepsTheirPlace(t *testing.T) {
	_, addr := serve(t, goneQuiet())
	guest := newPlayer(t)
	_, created := openRoom(t, addr, TopologyStar)
	first, _ := joinWithProof(t, addr, created.Room, guest.id, guest.proof(created.Room))
	heard := make(chan error, 1)
	go func() { _, err := first.ReadText(MaxMessageBytes); heard <- err }() // answers Pings meanwhile
	_, second := joinWithProof(t, addr, created.Room, guest.id, guest.proof(created.Room))
	if second.Type != "error" || second.Error != errPeerActive {
		t.Fatalf("expected the second socket to be refused, got %+v", second)
	}
	select {
	case err := <-heard:
		t.Fatalf("the first socket lost its place: %v", err)
	default:
	}
}

func TestOnlyTheHostsTokenTakesAQuietHostsPlace(t *testing.T) {
	_, addr := serve(t, goneQuiet())
	_, created := openRoom(t, addr, TopologyStar)
	if _, got := join(t, addr, created.Room, "host", strings.Repeat("0", len(created.HostToken))); got.Error != errPeerActive {
		t.Fatalf("expected a wrong token to be refused, got %+v", got)
	}
	if _, got := join(t, addr, created.Room, "host", created.HostToken); got.Type != "room_joined" {
		t.Fatalf("expected the host back in the room, got %+v", got)
	}
}

// Asking again and again mustn't ping a live socket so often that it counts as a flood.
func TestRepeatedJoinsDontPingALivePlayerOut(t *testing.T) {
	srv := NewSignalingServer(time.Minute)
	_, addr := serve(t, srv)
	host, created := openRoom(t, addr, TopologyMesh)
	go func() {
		for {
			if _, err := host.ReadText(MaxMessageBytes); err != nil {
				return
			}
		}
	}()
	for i := 0; i < 2*maxControlFramesPerRead; i++ {
		if _, got := join(t, addr, created.Room, "host", created.HostToken); got.Error != errPeerActive {
			t.Fatalf("join %d: expected the live host to keep its place, got %+v", i, got)
		}
	}
}

// Many sockets that ask for a player's place at once share one Ping. One each would get the player dropped.
func TestManyJoinsAtOnceSendALivePlayerOnePing(t *testing.T) {
	_, addr := serve(t, goneQuiet())
	guest := newPlayer(t)
	_, created := openRoom(t, addr, TopologyMesh)
	first, _ := joinWithProof(t, addr, created.Room, guest.id, guest.proof(created.Room))
	lost := make(chan error, 1)
	go func() {
		time.Sleep(100 * time.Millisecond) // a slow connection: the Pong comes after every join
		_, err := first.ReadText(MaxMessageBytes)
		lost <- err
	}()
	var wg sync.WaitGroup
	for i := 0; i < 2*maxControlFramesPerRead; i++ {
		c := dial(t, addr)
		sendJSON(t, c, SignalEnvelope{Type: "join_room", Room: created.Room, PeerID: guest.id, Proof: guest.proof(created.Room)})
		wg.Add(1)
		go func() {
			defer wg.Done()
			if data, err := c.ReadText(MaxMessageBytes); err != nil || !strings.Contains(string(data), errPeerActive) {
				t.Errorf("expected the join to be refused, got %s %v", data, err)
			}
		}()
	}
	wg.Wait()
	select {
	case err := <-lost:
		t.Fatalf("the player lost their place: %v", err)
	case <-time.After(100 * time.Millisecond):
	}
}
