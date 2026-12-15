package main

import (
	"context"
	"encoding/json"
	"net/http"
	"net/http/httptest"
	"strings"
	"testing"
	"time"
)

func TestMeshRoomReservesHostSlotAndReclaimRestoresPublicListing(t *testing.T) {
	srv := NewSignalingServer(time.Minute)
	ts := httptest.NewServer(srv.Handler())
	defer ts.Close()
	addr := strings.TrimPrefix(ts.URL, "http://")

	// 1. Create a 2-seat PUBLIC Mesh room
	host, err := dialWebSocket(addr, "/ws")
	if err != nil {
		t.Fatalf("dial host: %v", err)
	}
	sendJSON(t, host, SignalEnvelope{
		Type:     "create_room",
		PeerID:   "mesh-host",
		Topology: TopologyMesh,
		MaxPeers: 2,
		IsPublic: true,
		PresetID: "spades",
		HostName: "MeshHost",
	})
	created := readJSON(t, host)
	if created.Type != "room_created" || created.HostToken == "" {
		t.Fatalf("expected room_created with hostToken, got %+v", created)
	}

	// 2. First guest joins (room now has 2/2 peers)
	guest1, err := dialWebSocket(addr, "/ws")
	if err != nil {
		t.Fatalf("dial guest1: %v", err)
	}
	defer func() { _ = guest1.Close() }()
	sendJSON(t, guest1, SignalEnvelope{Type: "join_room", Room: created.Room, PeerID: "mesh-g1"})
	_ = readJSON(t, guest1)
	_ = readJSON(t, host) // peer_joined

	// 3. Host disconnects -> room is delisted from GET /rooms and reserves host's seat
	_ = host.Close()
	left := readJSON(t, guest1)
	if left.Type != "peer_left" || !left.HostLeft {
		t.Fatalf("expected peer_left with hostLeft=true, got %+v", left)
	}

	// 4. A second guest trying to take the absent Mesh host's seat must be rejected as room full
	guest2, err := dialWebSocket(addr, "/ws")
	if err != nil {
		t.Fatalf("dial guest2: %v", err)
	}
	defer func() { _ = guest2.Close() }()
	sendJSON(t, guest2, SignalEnvelope{Type: "join_room", Room: created.Room, PeerID: "mesh-g2"})
	rejected := readJSON(t, guest2)
	if rejected.Type != "error" || !strings.Contains(rejected.Error, "room full") {
		t.Fatalf("expected Mesh room to reserve absent host slot, got %+v", rejected)
	}

	// 5. Authenticated host reclaims the Mesh room -> succeeds AND restores public listing in GET /rooms
	host2, err := dialWebSocket(addr, "/ws")
	if err != nil {
		t.Fatalf("dial host2: %v", err)
	}
	defer func() { _ = host2.Close() }()
	sendJSON(t, host2, SignalEnvelope{
		Type:      "join_room",
		Room:      created.Room,
		PeerID:    "mesh-host",
		HostToken: created.HostToken,
	})
	rejoined := readJSON(t, host2)
	if rejoined.Type != "room_joined" {
		t.Fatalf("expected host reclaim to succeed, got %+v", rejoined)
	}

	// Guest1 leaves so the room has an open seat and should show up in GET /rooms again
	_ = guest1.Close()
	_ = readJSON(t, host2) // peer_left

	req, err := http.NewRequestWithContext(context.Background(), http.MethodGet, ts.URL+"/rooms", nil)
	if err != nil {
		t.Fatalf("build GET /rooms request: %v", err)
	}
	resp, err := ts.Client().Do(req)
	if err != nil {
		t.Fatalf("GET /rooms: %v", err)
	}
	defer func() { _ = resp.Body.Close() }()
	var listed struct {
		Rooms []PublicRoomInfo `json:"rooms"`
	}
	if err := json.NewDecoder(resp.Body).Decode(&listed); err != nil {
		t.Fatalf("decode /rooms: %v", err)
	}
	found := false
	for _, rm := range listed.Rooms {
		if rm.Room == created.Room {
			found = true
			break
		}
	}
	if !found {
		t.Fatalf("expected reclaimed public room %s to be re-listed in GET /rooms, got %+v", created.Room, listed.Rooms)
	}
}
