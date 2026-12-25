package main

import (
	"net/http/httptest"
	"strings"
	"testing"
)

// serve starts sig on a local port for the length of the test. It returns the HTTP server and the
// host:port that dial takes.
func serve(t *testing.T, sig *SignalingServer) (*httptest.Server, string) {
	t.Helper()
	ts := httptest.NewServer(sig.Handler())
	t.Cleanup(ts.Close)
	return ts, strings.TrimPrefix(ts.URL, "http://")
}

// dial opens a client WebSocket that closes when the test ends.
func dial(t *testing.T, addr string) *wsConn {
	t.Helper()
	c, err := dialWebSocket(addr, "/ws")
	if err != nil {
		t.Fatalf("dial: %v", err)
	}
	t.Cleanup(func() { _ = c.Close() })
	return c
}
