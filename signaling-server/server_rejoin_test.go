package main

import (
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

// A phone that switches from Wi-Fi to mobile data can't close its old socket, and the relay hears nothing of it.
func TestAPlayerWhosePhoneChangedNetworkGetsBackIn(t *testing.T) {
	_, addr := serve(t, goneQuiet())
	host, created := openRoom(t, addr, TopologyMesh)
	// Nobody reads this socket any more, so it answers no Ping.
	_, _ = join(t, addr, created.Room, "guest", "")
	if got := readJSON(t, host); got.Type != "peer_joined" {
		t.Fatalf("expected peer_joined, got %+v", got)
	}
	_, back := join(t, addr, created.Room, "guest", "")
	if back.Type != "room_joined" {
		t.Fatalf("expected the player back in the room, got %+v", back)
	}
	for _, want := range []string{"peer_left", "peer_joined"} {
		if got := readJSON(t, host); got.Type != want || got.PeerID != "guest" {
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
	_, created := openRoom(t, addr, TopologyStar)
	first, _ := join(t, addr, created.Room, "guest", "")
	heard := make(chan error, 1)
	go func() { _, err := first.ReadText(MaxMessageBytes); heard <- err }() // answers Pings meanwhile
	_, second := join(t, addr, created.Room, "guest", "")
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
	_, created := openRoom(t, addr, TopologyMesh)
	first, _ := join(t, addr, created.Room, "guest", "")
	lost := make(chan error, 1)
	go func() {
		time.Sleep(100 * time.Millisecond) // a slow connection: the Pong comes after every join
		_, err := first.ReadText(MaxMessageBytes)
		lost <- err
	}()
	var wg sync.WaitGroup
	for i := 0; i < 2*maxControlFramesPerRead; i++ {
		c := dial(t, addr)
		sendJSON(t, c, SignalEnvelope{Type: "join_room", Room: created.Room, PeerID: "guest"})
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
