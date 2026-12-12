package main

import (
	"bufio"
	"encoding/json"
	"errors"
	"io"
	"net"
	"net/http/httptest"
	"strings"
	"sync"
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

// A socket whose writer is blocked (its peer never reads) has new frames refused once its queue is
// full, and is closed rather than left half-delivered.
func TestEnqueueRefusesAndClosesAPeerThatStopsReading(t *testing.T) {
	server, client := net.Pipe() // nobody reads client, so the first write blocks
	defer client.Close()
	c := &wsConn{conn: server, br: bufio.NewReader(server), bw: bufio.NewWriter(server)}
	c.startWriter()
	payload := make([]byte, 16*1024)
	var err error
	for i := 0; i < 10*maxOutboundFrames && err == nil; i++ {
		err = c.Enqueue("", payload)
	}
	if !errors.Is(err, ErrClosed) {
		t.Fatalf("expected the full queue to refuse with ErrClosed, got %v", err)
	}
	select {
	case <-c.closed:
	default:
		t.Fatalf("a peer whose queue overflowed must be closed")
	}
	if err := c.Enqueue("", payload); !errors.Is(err, ErrClosed) {
		t.Fatalf("a closed peer must refuse later frames, got %v", err)
	}
}

// deadlineRecorder records every read deadline the socket sets, so a test can see whether control
// frames moved it.
type deadlineRecorder struct {
	net.Conn
	mu        sync.Mutex
	deadlines []time.Time
}

func (d *deadlineRecorder) SetReadDeadline(t time.Time) error {
	d.mu.Lock()
	d.deadlines = append(d.deadlines, t)
	d.mu.Unlock()
	return d.Conn.SetReadDeadline(t)
}

func maskedFrame(opcode byte, payload []byte) []byte {
	mask := [4]byte{0x11, 0x22, 0x33, 0x44}
	frame := []byte{0x80 | opcode, 0x80 | byte(len(payload)), mask[0], mask[1], mask[2], mask[3]}
	for i, b := range payload {
		frame = append(frame, b^mask[i%4])
	}
	return frame
}

// Ping frames read while waiting for a text frame are answered but never move the read deadline:
// the one deadline set when the read starts is the only one.
func TestPingFramesLeaveTheReadDeadlineUnchanged(t *testing.T) {
	server, client := net.Pipe()
	defer client.Close()
	rec := &deadlineRecorder{Conn: server}
	c := &wsConn{conn: rec, br: bufio.NewReader(rec), bw: bufio.NewWriter(rec), readTimeout: time.Second}
	go func() { _, _ = io.Copy(io.Discard, client) }() // drain the Pongs
	go func() {
		for i := 0; i < 5; i++ {
			_, _ = client.Write(maskedFrame(opPingFrame, []byte("hi")))
		}
		_, _ = client.Write(maskedFrame(opTextFrame, []byte("hello")))
	}()
	got, err := c.ReadText(MaxMessageBytes)
	if err != nil || string(got) != "hello" {
		t.Fatalf("ReadText = %q, %v; want hello", got, err)
	}
	rec.mu.Lock()
	defer rec.mu.Unlock()
	if len(rec.deadlines) != 1 {
		t.Fatalf("Ping processing changed the read deadline: %d deadlines set (%v), want 1", len(rec.deadlines), rec.deadlines)
	}
}
