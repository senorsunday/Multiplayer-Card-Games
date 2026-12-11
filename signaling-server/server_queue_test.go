package main

import (
	"encoding/json"
	"net/http/httptest"
	"strings"
	"testing"
	"time"
)

// A guest that stops reading must not delay relays to healthy guests; once its outbound queue
// overflows it is disconnected.
func TestStalledPeerDoesNotDelayHealthyRelayRecipients(t *testing.T) {
	srv := NewSignalingServer(time.Minute)
	ts := httptest.NewServer(srv.Handler())
	defer ts.Close()
	addr := strings.TrimPrefix(ts.URL, "http://")

	host, err := dialWebSocket(addr, "/ws")
	if err != nil {
		t.Fatalf("dial host: %v", err)
	}
	defer host.Close()
	sendJSON(t, host, SignalEnvelope{Type: "create_room", PeerID: "host"})
	code := readJSON(t, host).Room

	stalled, err := dialWebSocket(addr, "/ws")
	if err != nil {
		t.Fatalf("dial stalled: %v", err)
	}
	defer stalled.Close()
	sendJSON(t, stalled, SignalEnvelope{Type: "join_room", Room: code, PeerID: "stalled"})
	_ = readJSON(t, stalled)
	_ = readJSON(t, host) // peer_joined stalled

	healthy, err := dialWebSocket(addr, "/ws")
	if err != nil {
		t.Fatalf("dial healthy: %v", err)
	}
	defer healthy.Close()
	sendJSON(t, healthy, SignalEnvelope{Type: "join_room", Room: code, PeerID: "healthy"})
	_ = readJSON(t, healthy)
	_ = readJSON(t, host) // peer_joined healthy
	_ = readJSON(t, stalled)

	const messages = 40
	payload := json.RawMessage(`"` + strings.Repeat("x", 200*1024) + `"`)
	received := make(chan int, 1)
	go func() {
		healthy.SetReadTimeout(10 * time.Second)
		count := 0
		for count < messages {
			raw, err := healthy.ReadText(MaxMessageBytes + 1024)
			if err != nil {
				break
			}
			var env SignalEnvelope
			if json.Unmarshal(raw, &env) == nil && env.Type == "relay" {
				count++
			}
		}
		received <- count
	}()

	start := time.Now()
	for i := 0; i < messages; i++ {
		sendJSON(t, host, SignalEnvelope{Type: "relay", Payload: payload})
	}
	select {
	case count := <-received:
		if count != messages {
			t.Fatalf("healthy guest received %d of %d relays", count, messages)
		}
	case <-time.After(8 * time.Second):
		t.Fatalf("healthy guest was delayed by the stalled guest")
	}
	if elapsed := time.Since(start); elapsed > 4*time.Second {
		t.Fatalf("relays to the healthy guest took %v", elapsed)
	}
}
