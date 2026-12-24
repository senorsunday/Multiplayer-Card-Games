package main

import (
	"encoding/json"
	"net/http/httptest"
	"strings"
	"testing"
	"time"
)

func TestTransferHostMovesTheHostSeat(t *testing.T) {
	srv := NewSignalingServer(time.Minute)
	ts := httptest.NewServer(srv.Handler())
	defer ts.Close()
	addr := strings.TrimPrefix(ts.URL, "http://")
	dial := func() *wsConn {
		c, err := dialWebSocket(addr, "/ws")
		if err != nil {
			t.Fatalf("dial: %v", err)
		}
		return c
	}

	host := dial()
	defer host.Close()
	sendJSON(t, host, SignalEnvelope{Type: "create_room", PeerID: "h", Topology: TopologyStar, MaxPeers: 4})
	created := readJSON(t, host)
	if !strings.Contains(strings.Join(created.Capabilities, ","), "host_transfer") {
		t.Fatalf("room_created must advertise host_transfer, got %+v", created.Capabilities)
	}
	a, b := dial(), dial()
	defer a.Close()
	defer b.Close()
	sendJSON(t, a, SignalEnvelope{Type: "join_room", Room: created.Room, PeerID: "a"})
	_ = readJSON(t, a)
	_ = readJSON(t, host)
	sendJSON(t, b, SignalEnvelope{Type: "join_room", Room: created.Room, PeerID: "b"})
	_ = readJSON(t, b)
	_ = readJSON(t, host)

	// Only the host may transfer, and only to somebody in the room.
	sendJSON(t, a, SignalEnvelope{Type: "transfer_host", Target: "a"})
	if e := readJSON(t, a); e.Type != "error" || !strings.HasPrefix(e.Error, "host transfer") {
		t.Fatalf("a guest must not transfer the room, got %+v", e)
	}
	sendJSON(t, host, SignalEnvelope{Type: "transfer_host", Target: "nobody"})
	if e := readJSON(t, host); e.Type != "error" || !strings.HasPrefix(e.Error, "host transfer") {
		t.Fatalf("an absent target must be refused, got %+v", e)
	}

	sendJSON(t, host, SignalEnvelope{Type: "transfer_host", Target: "a", HostName: "Ann"})
	atA, atB, atHost := readJSON(t, a), readJSON(t, b), readJSON(t, host)
	for _, env := range []SignalEnvelope{atA, atB, atHost} {
		if env.Type != "host_changed" || env.HostID != "a" || len(env.Peers) != 3 {
			t.Fatalf("expected host_changed to a with 3 peers, got %+v", env)
		}
	}
	if atA.HostToken == "" || atA.HostToken == created.HostToken {
		t.Fatalf("the new host needs a fresh token, got %q", atA.HostToken)
	}
	if atB.HostToken != "" || atHost.HostToken != "" {
		t.Fatal("only the new host may see the token")
	}

	// Star routing now goes through the new host.
	sendJSON(t, b, SignalEnvelope{Type: "relay", Target: "a", Payload: json.RawMessage(`{"n":1}`)})
	if got := readJSON(t, a); got.Type != "relay" || got.PeerID != "b" {
		t.Fatalf("a guest must reach the new host, got %+v", got)
	}

	// The old host can come back as an ordinary guest, without a token.
	_ = host.Close()
	if left := readJSON(t, a); left.Type != "peer_left" || left.HostLeft {
		t.Fatalf("the old host leaving is not the host leaving, got %+v", left)
	}
	back := dial()
	defer back.Close()
	sendJSON(t, back, SignalEnvelope{Type: "join_room", Room: created.Room, PeerID: "h"})
	if joined := readJSON(t, back); joined.Type != "room_joined" || joined.HostID != "a" {
		t.Fatalf("the old host must rejoin as a guest, got %+v", joined)
	}

	// The new host's token reclaims the seat after a drop; the old token doesn't.
	_ = a.Close()
	_ = readJSON(t, back) // peer_left
	stale := dial()
	defer stale.Close()
	sendJSON(t, stale, SignalEnvelope{Type: "join_room", Room: created.Room, PeerID: "a", HostToken: created.HostToken})
	if e := readJSON(t, stale); e.Type != "error" {
		t.Fatalf("the old token must not reclaim the seat, got %+v", e)
	}
	sendJSON(t, stale, SignalEnvelope{Type: "join_room", Room: created.Room, PeerID: "a", HostToken: atA.HostToken})
	if joined := readJSON(t, stale); joined.Type != "room_joined" {
		t.Fatalf("the new host must reclaim with its token, got %+v", joined)
	}
}
