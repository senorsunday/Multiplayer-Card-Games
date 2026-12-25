package main

import (
	"bufio"
	"bytes"
	"encoding/binary"
	"errors"
	"io"
	"net"
	"net/http"
	"net/http/httptest"
	"testing"
	"time"
)

// readFrames feeds raw bytes from a client into a server socket and returns what it reads.
func readFrames(t *testing.T, maxBytes int64, raw ...[]byte) ([]byte, error) {
	t.Helper()
	server, client := net.Pipe()
	defer server.Close()
	go func() { _, _ = io.Copy(io.Discard, client) }() // Pong and Close replies
	go func() {
		_, _ = client.Write(bytes.Join(raw, nil))
		_ = client.Close()
	}()
	c := &wsConn{conn: server, br: bufio.NewReader(server), bw: bufio.NewWriter(server), readTimeout: 5 * time.Second}
	return c.ReadText(maxBytes)
}

// frame is maskedFrame with the FIN bit cleared when more fragments follow.
func frame(opcode byte, fin bool, payload string) []byte {
	f := maskedFrame(opcode, []byte(payload))
	if !fin {
		f[0] &^= 0x80
	}
	return f
}

func TestReadTextJoinsFragmentsAndRefusesBrokenFrames(t *testing.T) {
	text, cont, ping, pong := byte(opTextFrame), byte(opContinuationFrame), byte(opPingFrame), byte(opPongFrame)
	flood := bytes.Repeat(frame(pong, true, ""), maxControlFramesPerRead+1)
	cases := []struct {
		name string
		raw  [][]byte
		want string
		err  error
	}{
		{"fragments with a ping between", [][]byte{frame(text, false, "he"), frame(ping, true, "p"), frame(cont, false, "l"), frame(cont, true, "lo")}, "hello", nil},
		{"unsolicited pong is skipped", [][]byte{frame(pong, true, ""), frame(text, true, "ok")}, "ok", nil},
		{"continuation without a start", [][]byte{frame(cont, true, "x")}, "", ErrProtocol},
		{"new text inside a fragment", [][]byte{frame(text, false, "a"), frame(text, true, "b")}, "", ErrProtocol},
		{"fragmented ping", [][]byte{frame(ping, false, "")}, "", ErrProtocol},
		{"binary frame", [][]byte{frame(0x2, true, "x")}, "", ErrProtocol},
		{"unmasked frame", [][]byte{{0x81, 0x01, 'x'}}, "", ErrUnmaskedFrame},
		{"fragments adding up past the limit", [][]byte{frame(text, false, "0123456"), frame(cont, true, "789")}, "", ErrPayloadTooLarge},
		{"pong flood", [][]byte{flood}, "", ErrTooManyControlFrames},
		{"close", [][]byte{frame(opCloseFrame, true, "")}, "", ErrClosed},
	}
	for _, c := range cases {
		t.Run(c.name, func(t *testing.T) {
			got, err := readFrames(t, 9, c.raw...)
			if string(got) != c.want || !errors.Is(err, c.err) {
				t.Fatalf("got %q, %v; want %q, %v", got, err, c.want, c.err)
			}
		})
	}
}

func TestReadTextRefusesALengthOverTheLimitBeforeReadingIt(t *testing.T) {
	// Only headers are sent, so an answer means the payload was never waited for or allocated.
	for name, length := range map[string]uint64{"over the limit": MaxMessageBytes + 1, "negative as int64": 1 << 63} {
		header := binary.BigEndian.AppendUint64([]byte{0x81, 0x80 | 127}, length)
		if _, err := readFrames(t, MaxMessageBytes, header); !errors.Is(err, ErrPayloadTooLarge) {
			t.Errorf("%s: got %v, want ErrPayloadTooLarge", name, err)
		}
	}
}

func TestReadTextReportsAConnectionCutAnywhereInAFrame(t *testing.T) {
	long := bytes.Repeat([]byte("x"), 200)
	whole := append([]byte{0x81, 0x80 | 126, 0, 200, 0, 0, 0, 0}, long...) // an all-zero mask leaves the text as is
	if got, err := readFrames(t, 1000, whole); err != nil || !bytes.Equal(got, long) {
		t.Fatalf("the whole frame must read back, got %d bytes, %v", len(got), err)
	}
	for _, cut := range []int{0, 1, 3, 6, 50} {
		if got, err := readFrames(t, 1000, whole[:cut]); err == nil {
			t.Errorf("cut after %d bytes: read %q without an error", cut, got)
		}
	}
}

func TestFramesOfEveryLengthEncodingRoundTrip(t *testing.T) {
	for _, n := range []int{0, 1, 125, 126, 65535, 65536} {
		for _, fromClient := range []bool{true, false} {
			a, b := net.Pipe()
			sender := &wsConn{conn: a, br: bufio.NewReader(a), bw: bufio.NewWriter(a), isClient: fromClient}
			receiver := &wsConn{conn: b, br: bufio.NewReader(b), bw: bufio.NewWriter(b), isClient: !fromClient, readTimeout: 5 * time.Second}
			want := bytes.Repeat([]byte("k"), n)
			sent := make(chan error, 1)
			go func() { sent <- sender.WriteText(want) }()
			got, err := receiver.ReadText(1 << 20)
			if err != nil || !bytes.Equal(got, want) {
				t.Errorf("%d bytes, from client %v: got %d bytes, %v", n, fromClient, len(got), err)
			}
			if err := <-sent; err != nil {
				t.Errorf("%d bytes, from client %v: write: %v", n, fromClient, err)
			}
			_, _ = a.Close(), b.Close()
		}
	}
}

func TestNothingFollowsACloseFrame(t *testing.T) {
	var wire bytes.Buffer
	server, client := net.Pipe()
	defer server.Close()
	defer client.Close()
	c := &wsConn{conn: server, bw: bufio.NewWriter(&wire)}
	if err := c.writeFrame(opCloseFrame, nil); err != nil {
		t.Fatal(err)
	}
	if err := c.WriteText([]byte("late")); !errors.Is(err, ErrClosed) {
		t.Fatalf("got %v, want ErrClosed", err)
	}
	if !bytes.Equal(wire.Bytes(), []byte{0x80 | opCloseFrame, 0}) {
		t.Fatalf("only the Close frame may be sent, got %x", wire.Bytes())
	}
}

func TestUpgradeRefusesRequestsThatAreNotAWebSocketFromAnAllowedPage(t *testing.T) {
	valid := map[string]string{"Upgrade": "websocket", "Sec-WebSocket-Key": "dGhlIHNhbXBsZSBub25jZQ==", "Sec-WebSocket-Version": "13"}
	cases := []struct {
		name, method, header, value string
		want                        int
	}{
		{"post", http.MethodPost, "", "", http.StatusMethodNotAllowed},
		{"another site", http.MethodGet, "Origin", "https://evil.example", http.StatusForbidden},
		{"plain request", http.MethodGet, "Upgrade", "", http.StatusBadRequest},
		{"short key", http.MethodGet, "Sec-WebSocket-Key", "short", http.StatusBadRequest},
		{"old version", http.MethodGet, "Sec-WebSocket-Version", "8", http.StatusUpgradeRequired},
		// The recorder has no connection to take over, so a request that passes every check ends here.
		{"all checks passed", http.MethodGet, "", "", http.StatusInternalServerError},
	}
	for _, c := range cases {
		t.Run(c.name, func(t *testing.T) {
			r := httptest.NewRequest(c.method, "/ws", nil)
			for k, v := range valid {
				r.Header.Set(k, v)
			}
			if c.header != "" {
				r.Header.Set(c.header, c.value)
			}
			rec := httptest.NewRecorder()
			if conn, err := upgradeWebSocket(rec, r); err == nil || conn != nil {
				t.Fatal("the upgrade must fail")
			}
			if rec.Code != c.want {
				t.Fatalf("got %d, want %d", rec.Code, c.want)
			}
		})
	}
}

func TestQueuedFramesForARoomTheSocketLeftAreDropped(t *testing.T) {
	server, client := net.Pipe()
	defer client.Close()
	c := &wsConn{conn: server, br: bufio.NewReader(server), bw: bufio.NewWriter(server)}
	c.startWriter()
	c.setRoom("NEW")
	for _, f := range []struct{ room, text string }{{"OLD", "stale"}, {"NEW", "current"}, {"", "always"}} {
		if err := c.Enqueue(f.room, []byte(f.text)); err != nil {
			t.Fatal(err)
		}
	}
	closed := make(chan struct{})
	go func() { _ = c.FlushAndClose(); close(closed) }()
	reader := &wsConn{conn: client, br: bufio.NewReader(client), isClient: true, readTimeout: 5 * time.Second}
	for _, want := range []string{"current", "always"} {
		if got, err := reader.ReadText(100); err != nil || string(got) != want {
			t.Fatalf("got %q, %v; want %q", got, err, want)
		}
	}
	<-closed
}
