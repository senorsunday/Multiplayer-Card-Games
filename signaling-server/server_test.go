package main

import (
	"encoding/json"
	"errors"
	"fmt"
	"net"
	"net/http"
	"net/http/httptest"
	"os"
	"strings"
	"sync"
	"sync/atomic"
	"testing"
	"time"
)

func sendJSON(t *testing.T, c *wsConn, env SignalEnvelope) {
	t.Helper()
	b, err := json.Marshal(env)
	if err != nil {
		t.Fatalf("marshal: %v", err)
	}
	if err := c.WriteText(b); err != nil {
		t.Fatalf("write: %v", err)
	}
}

// expectPeerClose reads until the server closes the connection. It fails if the read deadline expires
// first (the server kept the socket open) or, unless allowText is set, if any text frame arrives.
func expectPeerClose(t *testing.T, c *wsConn, wait time.Duration, allowText bool) {
	t.Helper()
	c.SetReadTimeout(wait)
	for {
		raw, err := c.ReadText(MaxMessageBytes)
		if err == nil {
			if !allowText {
				t.Fatalf("expected the server to close the connection, got frame %q", string(raw))
			}
			continue
		}
		var ne net.Error
		if errors.As(err, &ne) && ne.Timeout() {
			t.Fatalf("server did not close the connection within %v", wait)
		}
		return
	}
}

func readJSON(t *testing.T, c *wsConn) SignalEnvelope {
	t.Helper()
	raw, err := c.ReadText(MaxMessageBytes)
	if err != nil {
		t.Fatalf("read: %v", err)
	}
	var env SignalEnvelope
	if err := json.Unmarshal(raw, &env); err != nil {
		t.Fatalf("unmarshal %q: %v", string(raw), err)
	}
	return env
}

// Tests assert the server's defaults, so settings from the developer's environment don't apply.
func TestMain(m *testing.M) {
	for _, key := range []string{
		"ALLOWED_ORIGINS", "MAX_ROOMS", "MAX_CONNS", "MAX_CONNS_PER_IP", "TURN_CREDENTIAL_TTL_SECONDS",
		"METRICS_TOKEN", "TRUST_X_FORWARDED_FOR", "FLY_APP_NAME", "TRUST_FLY_CLIENT_IP", "TURN_URL",
		"TURN_SHARED_SECRET", "STUN_URLS", "ALLOW_PUBLIC_STATIC_TURN", "TURN_USERNAME", "TURN_CREDENTIAL",
	} {
		_ = os.Unsetenv(key)
	}
	// The Origin allowlist is read when the package loads; use the published default.
	allowedOrigins = parseAllowedOrigins("")
	os.Exit(m.Run())
}

func TestHealthzAndRoomCap32(t *testing.T) {
	sig := NewSignalingServer(5 * time.Minute)
	ts := httptest.NewServer(sig.Handler())
	defer ts.Close()

	resp, err := http.Get(ts.URL + "/healthz")
	if err != nil {
		t.Fatalf("healthz: %v", err)
	}
	defer resp.Body.Close()
	if resp.StatusCode != http.StatusOK {
		t.Fatalf("expected 200, got %d", resp.StatusCode)
	}
	var body map[string]any
	if err := json.NewDecoder(resp.Body).Decode(&body); err != nil {
		t.Fatalf("decode: %v", err)
	}
	if int(body["maxPeersPerRoom"].(float64)) != 32 {
		t.Fatalf("expected maxPeersPerRoom=32, got %v", body["maxPeersPerRoom"])
	}
}

func TestLargeStarRoom16PeersAndHostOnlyRouting(t *testing.T) {
	sig := NewSignalingServer(5 * time.Minute)
	ts := httptest.NewServer(sig.Handler())
	defer ts.Close()
	addr := strings.TrimPrefix(ts.URL, "http://")

	host, err := dialWebSocket(addr, "/ws")
	if err != nil {
		t.Fatalf("dial host: %v", err)
	}
	defer host.Close()

	sendJSON(t, host, SignalEnvelope{
		Type:     "create_room",
		PeerID:   "host-0",
		Topology: TopologyStar,
		MaxPeers: 16,
	})
	created := readJSON(t, host)
	if created.Type != "room_created" || len(created.Room) != 6 || created.Topology != TopologyStar {
		t.Fatalf("unexpected create response: %+v", created)
	}

	guests := make([]*wsConn, 0, 15)
	defer func() {
		for _, g := range guests {
			_ = g.Close()
		}
	}()

	for i := 1; i <= 15; i++ {
		g, err := dialWebSocket(addr, "/ws")
		if err != nil {
			t.Fatalf("dial guest %d: %v", i, err)
		}
		guests = append(guests, g)
		peerID := fmt.Sprintf("peer-%02d", i)
		sendJSON(t, g, SignalEnvelope{Type: "join_room", Room: created.Room, PeerID: peerID})
		joined := readJSON(t, g)
		if joined.Type != "room_joined" || joined.HostID != "host-0" || joined.Topology != TopologyStar {
			t.Fatalf("unexpected join for %s: %+v", peerID, joined)
		}
		// Only host receives peer_joined in star topology
		notif := readJSON(t, host)
		if notif.Type != "peer_joined" || notif.PeerID != peerID {
			t.Fatalf("expected host peer_joined for %s, got %+v", peerID, notif)
		}
	}

	// 17th peer should be rejected because room maxPeers=16
	overflow, err := dialWebSocket(addr, "/ws")
	if err != nil {
		t.Fatalf("dial overflow: %v", err)
	}
	defer overflow.Close()
	sendJSON(t, overflow, SignalEnvelope{Type: "join_room", Room: created.Room, PeerID: "peer-16"})
	errEnv := readJSON(t, overflow)
	if errEnv.Type != "error" || !strings.Contains(errEnv.Error, "room full") {
		t.Fatalf("expected room full error, got %+v", errEnv)
	}

	// Untargeted offer from guest in star mode routes strictly to host
	sendJSON(t, guests[0], SignalEnvelope{
		Type:    "offer",
		Payload: json.RawMessage(`{"sdp":"star-offer"}`),
	})
	offerAtHost := readJSON(t, host)
	if offerAtHost.Type != "offer" || offerAtHost.PeerID != "peer-01" {
		t.Fatalf("expected offer from peer-01 at host, got %+v", offerAtHost)
	}

	// Targeted answer from host reaches peer-01 cleanly
	sendJSON(t, host, SignalEnvelope{
		Type:    "answer",
		Target:  "peer-01",
		Payload: json.RawMessage(`{"sdp":"star-answer"}`),
	})
	ans := readJSON(t, guests[0])
	if ans.Type != "answer" || ans.PeerID != "host-0" {
		t.Fatalf("expected answer from host-0 at peer-01, got %+v", ans)
	}
}

func TestMeshConcurrentJoinAndHostDisconnectNotification(t *testing.T) {
	sig := NewSignalingServer(5 * time.Minute)
	ts := httptest.NewServer(sig.Handler())
	defer ts.Close()
	addr := strings.TrimPrefix(ts.URL, "http://")

	host, err := dialWebSocket(addr, "/ws")
	if err != nil {
		t.Fatalf("dial host: %v", err)
	}
	sendJSON(t, host, SignalEnvelope{Type: "create_room", PeerID: "host-mesh"})
	created := readJSON(t, host)

	var wg sync.WaitGroup
	peerConns := make([]*wsConn, 4)
	for i := 0; i < 4; i++ {
		wg.Add(1)
		go func(idx int) {
			defer wg.Done()
			c, err := dialWebSocket(addr, "/ws")
			if err != nil {
				t.Errorf("dial %d: %v", idx, err)
				return
			}
			peerConns[idx] = c
			sendJSON(t, c, SignalEnvelope{
				Type:   "join_room",
				Room:   created.Room,
				PeerID: fmt.Sprintf("mesh-peer-%d", idx),
			})
			env := readJSON(t, c)
			if env.Type != "room_joined" {
				t.Errorf("expected room_joined, got %+v", env)
			}
		}(i)
	}
	wg.Wait()
	defer func() {
		for _, c := range peerConns {
			if c != nil {
				_ = c.Close()
			}
		}
	}()

	// Close host and ensure a remaining peer observes hostLeft=true
	_ = host.Close()
	foundHostLeft := false
	for i := 0; i < 6; i++ {
		env := readJSON(t, peerConns[0])
		if env.Type == "peer_left" && env.PeerID == "host-mesh" && env.HostLeft {
			foundHostLeft = true
			break
		}
	}
	if !foundHostLeft {
		t.Fatalf("expected peer_left with hostLeft=true")
	}
}

type fakeClock struct {
	mu  sync.Mutex
	now time.Time
}

func newFakeClock(start time.Time) *fakeClock {
	return &fakeClock{now: start}
}

func (c *fakeClock) Now() time.Time {
	c.mu.Lock()
	defer c.mu.Unlock()
	return c.now
}

func (c *fakeClock) Advance(d time.Duration) {
	c.mu.Lock()
	defer c.mu.Unlock()
	c.now = c.now.Add(d)
}

func TestMalformedJSONAndRoomTTLExpiry(t *testing.T) {
	clock := newFakeClock(time.Now())
	sig := NewSignalingServer(1 * time.Minute)
	sig.nowFunc = clock.Now
	ts := httptest.NewServer(sig.Handler())
	defer ts.Close()
	addr := strings.TrimPrefix(ts.URL, "http://")

	c, err := dialWebSocket(addr, "/ws")
	if err != nil {
		t.Fatalf("dial: %v", err)
	}
	defer c.Close()

	if err := c.WriteText([]byte("{not-json")); err != nil {
		t.Fatalf("write malformed: %v", err)
	}
	errEnv := readJSON(t, c)
	if errEnv.Type != "error" || !strings.Contains(errEnv.Error, "malformed") {
		t.Fatalf("expected malformed error, got %+v", errEnv)
	}

	sendJSON(t, c, SignalEnvelope{Type: "create_room", PeerID: "ttl-host", Topology: "ring"})
	topoErr := readJSON(t, c)
	if topoErr.Type != "error" || !strings.Contains(topoErr.Error, "topology") {
		t.Fatalf("expected topology error, got %+v", topoErr)
	}

	sendJSON(t, c, SignalEnvelope{Type: "create_room", PeerID: "ttl-host"})
	_ = readJSON(t, c)

	clock.Advance(2 * time.Minute)
	if removed := sig.CleanupExpiredRooms(); removed != 1 {
		t.Fatalf("expected 1 expired room cleaned up, got %d", removed)
	}
}

func TestMetricsIceServersAndRateLimiting(t *testing.T) {
	t.Setenv("TURN_URL", "turn:turn.example.com:3478")
	t.Setenv("TURN_USERNAME", "carduser")
	t.Setenv("TURN_CREDENTIAL", "cardpass")

	// Static TURN credentials must NOT be exposed publicly on /ice-servers unless explicitly opted in.
	defaultSig := NewSignalingServer(2 * time.Minute)
	if len(defaultSig.buildIceServersForRequest()) != 1 {
		t.Fatalf("expected static TURN credentials to stay hidden by default, got %+v", defaultSig.buildIceServersForRequest())
	}

	// Ephemeral HMAC TURN credentials via TURN_SHARED_SECRET are generated per request.
	t.Setenv("TURN_SHARED_SECRET", "super-secret-coturn-key")
	clock := newFakeClock(time.Now())
	sig := NewSignalingServer(2 * time.Minute)
	sig.nowFunc = clock.Now
	// Tight per-IP message limiter for deterministic rate-limit testing
	sig.msgLimiter = newIPRateLimiter(2.0, 0.0, func() time.Time { return sig.nowFunc() })

	ts := httptest.NewServer(sig.Handler())
	defer ts.Close()
	addr := strings.TrimPrefix(ts.URL, "http://")

	// 1. /ice-servers returns STUN + ephemeral HMAC TURN entry (never the static password)
	iceResp, err := http.Get(ts.URL + "/ice-servers")
	if err != nil {
		t.Fatalf("ice-servers: %v", err)
	}
	defer iceResp.Body.Close()
	var icePayload struct {
		IceServers []IceServerConfig `json:"iceServers"`
	}
	if err := json.NewDecoder(iceResp.Body).Decode(&icePayload); err != nil {
		t.Fatalf("decode ice-servers: %v", err)
	}
	if len(icePayload.IceServers) != 2 || !strings.Contains(icePayload.IceServers[1].Username, ":") || icePayload.IceServers[1].Credential == "cardpass" || icePayload.IceServers[1].Credential == "" {
		t.Fatalf("expected STUN + ephemeral HMAC TURN server, got %+v", icePayload.IceServers)
	}

	// 2. Per-IP message rate limiter rejects 3rd burst message
	c, err := dialWebSocket(addr, "/ws")
	if err != nil {
		t.Fatalf("dial: %v", err)
	}
	defer c.Close()

	sendJSON(t, c, SignalEnvelope{Type: "create_room", PeerID: "rate-host"})
	_ = readJSON(t, c)
	sendJSON(t, c, SignalEnvelope{Type: "offer", Payload: json.RawMessage(`{"sdp":"1"}`)})
	sendJSON(t, c, SignalEnvelope{Type: "offer", Payload: json.RawMessage(`{"sdp":"2"}`)})
	rlErr := readJSON(t, c)
	if rlErr.Type != "error" || !strings.Contains(rlErr.Error, "rate limit") {
		t.Fatalf("expected rate limit error on 3rd burst message, got %+v", rlErr)
	}

	// 3. /metrics exposes room, peer, and rate-limited counters
	mResp, err := http.Get(ts.URL + "/metrics")
	if err != nil {
		t.Fatalf("metrics: %v", err)
	}
	defer mResp.Body.Close()
	var metrics map[string]any
	if err := json.NewDecoder(mResp.Body).Decode(&metrics); err != nil {
		t.Fatalf("decode metrics: %v", err)
	}
	if int(metrics["totalRoomsCreated"].(float64)) != 1 {
		t.Fatalf("expected totalRoomsCreated=1, got %v", metrics["totalRoomsCreated"])
	}
	if int(metrics["totalRateLimited"].(float64)) < 1 {
		t.Fatalf("expected totalRateLimited>=1, got %v", metrics["totalRateLimited"])
	}
}

func TestRelayEnvelopeAndCapabilities(t *testing.T) {
	sig := NewSignalingServer(5 * time.Minute)
	ts := httptest.NewServer(sig.Handler())
	defer ts.Close()
	addr := strings.TrimPrefix(ts.URL, "http://")

	host, err := dialWebSocket(addr, "/ws")
	if err != nil {
		t.Fatalf("dial host: %v", err)
	}
	defer host.Close()

	sendJSON(t, host, SignalEnvelope{Type: "create_room", PeerID: "host-a", Topology: TopologyMesh})
	created := readJSON(t, host)
	if len(created.Capabilities) == 0 || created.Capabilities[0] != "relay" {
		t.Fatalf("expected relay capability in room_created, got %+v", created.Capabilities)
	}

	guest, err := dialWebSocket(addr, "/ws")
	if err != nil {
		t.Fatalf("dial guest: %v", err)
	}
	defer guest.Close()

	sendJSON(t, guest, SignalEnvelope{Type: "join_room", Room: created.Room, PeerID: "guest-b"})
	joined := readJSON(t, guest)
	if len(joined.Capabilities) == 0 || joined.Capabilities[0] != "relay" {
		t.Fatalf("expected relay capability in room_joined, got %+v", joined.Capabilities)
	}
	_ = readJSON(t, host) // peer_joined

	sendJSON(t, host, SignalEnvelope{
		Type:    "relay",
		Target:  "guest-b",
		Payload: json.RawMessage(`{"mcg_relay":true,"k":"kx","pub":"abc123"}`),
	})
	relayed := readJSON(t, guest)
	if relayed.Type != "relay" || relayed.PeerID != "host-a" || !strings.Contains(string(relayed.Payload), "abc123") {
		t.Fatalf("unexpected relayed envelope: %+v", relayed)
	}
}

func TestPublicRoomsDirectory(t *testing.T) {
	srv := NewSignalingServer(time.Minute)
	ts := httptest.NewServer(srv.Handler())
	defer ts.Close()
	addr := strings.TrimPrefix(ts.URL, "http://")

	privHost, err := dialWebSocket(addr, "/ws")
	if err != nil {
		t.Fatalf("dial privHost: %v", err)
	}
	defer privHost.Close()
	sendJSON(t, privHost, SignalEnvelope{Type: "create_room", PeerID: "priv-1", MaxPeers: 4})
	_ = readJSON(t, privHost)

	pubHost, err := dialWebSocket(addr, "/ws")
	if err != nil {
		t.Fatalf("dial pubHost: %v", err)
	}
	defer pubHost.Close()
	sendJSON(t, pubHost, SignalEnvelope{
		Type:     "create_room",
		PeerID:   "pub-1",
		MaxPeers: 2,
		IsPublic: true,
		PresetID: "hearts",
		HostName: "Sam",
	})
	created := readJSON(t, pubHost)

	resp, err := http.Get(ts.URL + "/rooms")
	if err != nil {
		t.Fatalf("GET /rooms: %v", err)
	}
	defer resp.Body.Close()
	var payload struct {
		Rooms []PublicRoomInfo `json:"rooms"`
	}
	if err := json.NewDecoder(resp.Body).Decode(&payload); err != nil {
		t.Fatalf("decode /rooms: %v", err)
	}
	if len(payload.Rooms) != 1 {
		t.Fatalf("expected 1 public room, got %+v", payload.Rooms)
	}
	if payload.Rooms[0].Room != created.Room || payload.Rooms[0].PresetID != "hearts" || payload.Rooms[0].HostName != "Sam" || payload.Rooms[0].Players != 1 {
		t.Fatalf("unexpected public room entry: %+v", payload.Rooms[0])
	}

	// Filling the room removes it from open public rooms
	guest, err := dialWebSocket(addr, "/ws")
	if err != nil {
		t.Fatalf("dial guest: %v", err)
	}
	defer guest.Close()
	sendJSON(t, guest, SignalEnvelope{Type: "join_room", Room: created.Room, PeerID: "pub-2"})
	_ = readJSON(t, guest)

	resp2, err := http.Get(ts.URL + "/rooms")
	if err != nil {
		t.Fatalf("GET /rooms after fill: %v", err)
	}
	defer resp2.Body.Close()
	var payload2 struct {
		Rooms []PublicRoomInfo `json:"rooms"`
	}
	if err := json.NewDecoder(resp2.Body).Decode(&payload2); err != nil {
		t.Fatalf("decode /rooms after fill: %v", err)
	}
	if len(payload2.Rooms) != 0 {
		t.Fatalf("expected full room to be excluded, got %+v", payload2.Rooms)
	}
}

func TestSecurityHardeningMetricsTokenMaxRoomsAndAntiSpoofIP(t *testing.T) {
	t.Setenv("METRICS_TOKEN", "s3cr3t-metrics")
	t.Setenv("MAX_ROOMS", "1")

	srv := NewSignalingServer(time.Minute)
	ts := httptest.NewServer(srv.Handler())
	defer ts.Close()
	addr := strings.TrimPrefix(ts.URL, "http://")

	// 1. /metrics rejects missing/invalid token and accepts valid Bearer token
	unauth, err := http.Get(ts.URL + "/metrics")
	if err != nil {
		t.Fatalf("GET /metrics unauth: %v", err)
	}
	_ = unauth.Body.Close()
	if unauth.StatusCode != http.StatusUnauthorized {
		t.Fatalf("expected 401 without token, got %d", unauth.StatusCode)
	}

	req, _ := http.NewRequest(http.MethodGet, ts.URL+"/metrics", nil)
	req.Header.Set("Authorization", "Bearer s3cr3t-metrics")
	authResp, err := http.DefaultClient.Do(req)
	if err != nil {
		t.Fatalf("GET /metrics auth: %v", err)
	}
	_ = authResp.Body.Close()
	if authResp.StatusCode != http.StatusOK {
		t.Fatalf("expected 200 with valid token, got %d", authResp.StatusCode)
	}
	if authResp.Header.Get("X-Content-Type-Options") != "nosniff" {
		t.Fatalf("expected nosniff security header")
	}

	// 2. X-Forwarded-For and Fly-Client-IP cannot spoof client IP on self-hosted deployments by default
	spoofReq := httptest.NewRequest(http.MethodGet, "/rooms", nil)
	spoofReq.RemoteAddr = "198.51.100.7:12345"
	spoofReq.Header.Set("X-Forwarded-For", "1.2.3.4")
	spoofReq.Header.Set("Fly-Client-IP", "203.0.113.9")
	if got := srv.extractClientIP(spoofReq); got != "198.51.100.7" {
		t.Fatalf("expected spoofed XFF and Fly-Client-IP to be ignored without FLY_APP_NAME, got %q", got)
	}
	// When running on Fly.io (FLY_APP_NAME set), authoritative Fly-Client-IP is honored
	t.Setenv("FLY_APP_NAME", "multiplayer-card-games-signaling")
	flySrv := NewSignalingServer(time.Minute)
	if got := flySrv.extractClientIP(spoofReq); got != "203.0.113.9" {
		t.Fatalf("expected Fly-Client-IP to be honored when FLY_APP_NAME is set, got %q", got)
	}

	// 3. MAX_ROOMS=1 blocks creating a 2nd concurrent room
	h1, err := dialWebSocket(addr, "/ws")
	if err != nil {
		t.Fatalf("dial h1: %v", err)
	}
	defer h1.Close()
	sendJSON(t, h1, SignalEnvelope{Type: "create_room", PeerID: "h1"})
	if r := readJSON(t, h1); r.Type != "room_created" {
		t.Fatalf("expected room_created, got %+v", r)
	}

	h2, err := dialWebSocket(addr, "/ws")
	if err != nil {
		t.Fatalf("dial h2: %v", err)
	}
	defer h2.Close()
	sendJSON(t, h2, SignalEnvelope{Type: "create_room", PeerID: "h2"})
	if r := readJSON(t, h2); r.Type != "error" || !strings.Contains(r.Error, "capacity") {
		t.Fatalf("expected capacity error for 2nd room, got %+v", r)
	}

	// 4. GET /rooms honors connLimiter
	srv.connLimiter = newIPRateLimiter(1.0, 0.0, func() time.Time { return srv.nowFunc() })
	r1, _ := http.Get(ts.URL + "/rooms")
	_ = r1.Body.Close()
	r2, _ := http.Get(ts.URL + "/rooms")
	_ = r2.Body.Close()
	if r1.StatusCode != http.StatusOK || r2.StatusCode != http.StatusTooManyRequests {
		t.Fatalf("expected 200 then 429 on /rooms, got %d and %d", r1.StatusCode, r2.StatusCode)
	}

	// 5. Oversized PeerID (>128 chars) is rejected
	sendJSON(t, h1, SignalEnvelope{Type: "create_room", PeerID: strings.Repeat("a", 129)})
	if r := readJSON(t, h1); r.Type != "error" || !strings.Contains(r.Error, "peerId") {
		t.Fatalf("expected peerId length error, got %+v", r)
	}

	// 6. Unmasked client WebSocket frame is rejected per RFC 6455
	srv.connLimiter = newIPRateLimiter(DefaultConnBurst, DefaultConnRefill, func() time.Time { return srv.nowFunc() })
	rawClient, err := dialWebSocket(addr, "/ws")
	if err != nil {
		t.Fatalf("dial rawClient: %v", err)
	}
	defer rawClient.Close()
	// Write one raw unmasked text frame (as a non-compliant client would) while the reader stays in client mode.
	unmasked := []byte(`{"type":"create_room","peerId":"x"}`)
	if _, err := rawClient.conn.Write(append([]byte{0x81, byte(len(unmasked))}, unmasked...)); err != nil {
		t.Fatalf("write unmasked frame: %v", err)
	}
	expectPeerClose(t, rawClient, 2*time.Second, false)
}

func TestActivePeerIdHijackAndControlFrameFloodProtection(t *testing.T) {
	srv := NewSignalingServer(time.Minute)
	ts := httptest.NewServer(srv.Handler())
	defer ts.Close()
	addr := strings.TrimPrefix(ts.URL, "http://")

	// 1. Live host peerId cannot be hijacked by a second connection joining with the same peerId
	host, err := dialWebSocket(addr, "/ws")
	if err != nil {
		t.Fatalf("dial host: %v", err)
	}
	defer host.Close()
	sendJSON(t, host, SignalEnvelope{Type: "create_room", PeerID: "host-id"})
	created := readJSON(t, host)
	if created.Type != "room_created" {
		t.Fatalf("expected room_created, got %+v", created)
	}

	hijacker, err := dialWebSocket(addr, "/ws")
	if err != nil {
		t.Fatalf("dial hijacker: %v", err)
	}
	defer hijacker.Close()
	sendJSON(t, hijacker, SignalEnvelope{Type: "join_room", Room: created.Room, PeerID: "host-id"})
	resp := readJSON(t, hijacker)
	if resp.Type != "error" || !strings.Contains(resp.Error, "already active") {
		t.Fatalf("expected active peerId rejection, got %+v", resp)
	}

	// 2. Oversized Ping control frame (>125 bytes) violates RFC 6455 and closes connection
	badPingClient, err := dialWebSocket(addr, "/ws")
	if err != nil {
		t.Fatalf("dial badPingClient: %v", err)
	}
	defer badPingClient.Close()
	_ = badPingClient.writeFrame(opPingFrame, make([]byte, 130))
	if _, err := badPingClient.ReadText(MaxMessageBytes); err == nil {
		t.Fatalf("expected server to reject >125B ping control frame")
	}

	// 3. Consecutive Ping flood (>16 without a text frame) is terminated so it cannot bypass msgLimiter
	floodClient, err := dialWebSocket(addr, "/ws")
	if err != nil {
		t.Fatalf("dial floodClient: %v", err)
	}
	defer floodClient.Close()
	for i := 0; i < maxControlFramesPerRead+2; i++ {
		_ = floodClient.writeFrame(opPingFrame, []byte("p"))
	}
	_ = floodClient.WriteText([]byte(`{"type":"create_room","peerId":"flood"}`))
	if _, err := floodClient.ReadText(MaxMessageBytes); err == nil {
		t.Fatalf("expected server to close connection after excessive consecutive control frames")
	}

	// 4. Browser Cross-Site WebSocket Hijacking (non-empty Origin header) is rejected with 403
	cswshReq, _ := http.NewRequest(http.MethodGet, ts.URL+"/ws", nil)
	cswshReq.Header.Set("Upgrade", "websocket")
	cswshReq.Header.Set("Connection", "Upgrade")
	cswshReq.Header.Set("Sec-WebSocket-Key", "dGhlIHNhbXBsZSBub25jZQ==")
	cswshReq.Header.Set("Sec-WebSocket-Version", "13")
	cswshReq.Header.Set("Origin", "https://evil.example.com")
	cswshResp, err := http.DefaultClient.Do(cswshReq)
	if err != nil {
		t.Fatalf("cswsh request: %v", err)
	}
	_ = cswshResp.Body.Close()
	if cswshResp.StatusCode != http.StatusForbidden {
		t.Fatalf("expected 403 Forbidden for browser Origin on /ws, got %d", cswshResp.StatusCode)
	}

	// 4b. The published web build's Origin may connect (101 Switching Protocols).
	webReq, _ := http.NewRequest(http.MethodGet, ts.URL+"/ws", nil)
	webReq.Header.Set("Upgrade", "websocket")
	webReq.Header.Set("Connection", "Upgrade")
	webReq.Header.Set("Sec-WebSocket-Key", "dGhlIHNhbXBsZSBub25jZQ==")
	webReq.Header.Set("Sec-WebSocket-Version", "13")
	webReq.Header.Set("Origin", "https://senorsunday.github.io")
	webResp, err := http.DefaultClient.Do(webReq)
	if err != nil {
		t.Fatalf("web origin request: %v", err)
	}
	_ = webResp.Body.Close()
	if webResp.StatusCode != http.StatusSwitchingProtocols {
		t.Fatalf("expected 101 for the web build's Origin, got %d", webResp.StatusCode)
	}

	// 5. Non-GET method on read-only endpoints returns 405 Method Not Allowed
	postRooms, err := http.Post(ts.URL+"/rooms", "application/json", strings.NewReader("{}"))
	if err != nil {
		t.Fatalf("POST /rooms: %v", err)
	}
	_ = postRooms.Body.Close()
	if postRooms.StatusCode != http.StatusMethodNotAllowed {
		t.Fatalf("expected 405 for POST /rooms, got %d", postRooms.StatusCode)
	}

	// 6. Star topology blocks guest-to-guest targeted relay bypass
	starHost, err := dialWebSocket(addr, "/ws")
	if err != nil {
		t.Fatalf("dial starHost: %v", err)
	}
	defer starHost.Close()
	sendJSON(t, starHost, SignalEnvelope{Type: "create_room", PeerID: "sh", Topology: "star"})
	starRoom := readJSON(t, starHost).Room

	g1, _ := dialWebSocket(addr, "/ws")
	defer g1.Close()
	sendJSON(t, g1, SignalEnvelope{Type: "join_room", Room: starRoom, PeerID: "sg1"})
	_ = readJSON(t, g1)
	_ = readJSON(t, starHost) // peer_joined sg1

	g2, _ := dialWebSocket(addr, "/ws")
	defer g2.Close()
	sendJSON(t, g2, SignalEnvelope{Type: "join_room", Room: starRoom, PeerID: "sg2"})
	_ = readJSON(t, g2)
	_ = readJSON(t, starHost) // peer_joined sg2

	// Guest sg1 attempts direct targeted relay to guest sg2 (must be dropped)
	sendJSON(t, g1, SignalEnvelope{Type: "relay", Target: "sg2", Payload: json.RawMessage(`{"secret":1}`)})
	// A follow-up command on the same socket is answered only after the relay attempt was handled.
	sendJSON(t, g1, SignalEnvelope{Type: "noop"})
	if r := readJSON(t, g1); r.Type != "error" {
		t.Fatalf("expected error reply to follow-up noop, got %+v", r)
	}
	// Then host sends a legitimate message to sg2 -> sg2 must receive ONLY host's message, not sg1's
	sendJSON(t, starHost, SignalEnvelope{Type: "relay", Target: "sg2", Payload: json.RawMessage(`{"fromHost":true}`)})
	got := readJSON(t, g2)
	if got.PeerID != "sh" {
		t.Fatalf("expected sg2 to receive only star host message, got from %q: %+v", got.PeerID, got)
	}
}

func TestPerIPConnectionCapAndPreJoinIdleTimeout(t *testing.T) {
	t.Setenv("MAX_CONNS_PER_IP", "2")
	srv := NewSignalingServer(time.Minute)
	srv.preJoinTimeout = 120 * time.Millisecond
	ts := httptest.NewServer(srv.Handler())
	defer ts.Close()
	addr := strings.TrimPrefix(ts.URL, "http://")

	c1, err := dialWebSocket(addr, "/ws")
	if err != nil {
		t.Fatalf("dial c1: %v", err)
	}
	defer c1.Close()

	c2, err := dialWebSocket(addr, "/ws")
	if err != nil {
		t.Fatalf("dial c2: %v", err)
	}
	defer c2.Close()

	// 3rd concurrent socket from same IP is rejected before upgrade (429)
	if c3, err := dialWebSocket(addr, "/ws"); err == nil {
		_ = c3.Close()
		t.Fatalf("expected 3rd concurrent socket from same IP to be rejected by MAX_CONNS_PER_IP=2")
	}

	// Idle pre-join socket c1 is closed by server after preJoinTimeout (120ms)
	if _, err := c1.ReadText(MaxMessageBytes); err == nil {
		t.Fatalf("expected idle pre-join socket to be closed after preJoinTimeout")
	}
}

func TestWebSocketRejectsRsvBitsAndPingCannotExtendPreJoinTimeout(t *testing.T) {
	srv := NewSignalingServer(time.Minute)
	srv.preJoinTimeout = 180 * time.Millisecond
	ts := httptest.NewServer(srv.Handler())
	defer ts.Close()
	addr := strings.TrimPrefix(ts.URL, "http://")

	// 1. Frame with non-zero RSV1 bit (0xC1 = FIN|RSV1|TEXT) must be rejected immediately
	badConn, err := dialWebSocket(addr, "/ws")
	if err != nil {
		t.Fatalf("dial badConn: %v", err)
	}
	defer badConn.Close()
	// Masked empty text frame with RSV1 set: 0xC1, 0x80, 4-byte mask
	if _, err := badConn.conn.Write([]byte{0xC1, 0x80, 0x11, 0x22, 0x33, 0x44}); err != nil {
		t.Fatalf("write rsv frame: %v", err)
	}
	badConn.SetReadTimeout(time.Second)
	if _, err := badConn.ReadText(MaxMessageBytes); err == nil {
		t.Fatalf("expected server to close connection on non-zero RSV1 bit")
	}

	// 2. Repeated Ping frames must NOT reset preJoinTimeout
	pingConn, err := dialWebSocket(addr, "/ws")
	if err != nil {
		t.Fatalf("dial pingConn: %v", err)
	}
	defer pingConn.Close()
	// Pings start at 120ms and follow every 20ms (fewer than the control-frame cap, so only the
	// deadline can close the socket). Each valid Ping must get its Pong, and the socket must still
	// close near the original 180ms: closing on the first Ping would be at ~120ms, and a deadline
	// refreshed by the first Ping alone would hold it to ~300ms.
	var pongs atomic.Int32
	pingConn.onPong = func(payload []byte) {
		if string(payload) == "hi" {
			pongs.Add(1)
		}
	}
	start := time.Now()
	closedAt := make(chan time.Duration, 1)
	go func() {
		pingConn.SetReadTimeout(2 * time.Second)
		for {
			if _, err := pingConn.ReadText(MaxMessageBytes); err == nil {
				continue
			}
			closedAt <- time.Since(start)
			return
		}
	}()
	time.Sleep(120 * time.Millisecond)
	for i := 0; i < 8; i++ {
		if err := pingConn.writeFrame(opPingFrame, []byte("hi")); err != nil {
			break
		}
		time.Sleep(20 * time.Millisecond)
	}
	elapsed := <-closedAt
	if elapsed < 150*time.Millisecond {
		t.Fatalf("a valid Ping must not close the socket early; it closed after %v", elapsed)
	}
	if elapsed > 260*time.Millisecond {
		t.Fatalf("expected Ping frames not to extend preJoinTimeout past 180ms; socket closed after %v", elapsed)
	}
	if pongs.Load() == 0 {
		t.Fatalf("expected a Pong for each valid Ping before the deadline")
	}
}

func TestPreJoinSpamCannotExtendTimeoutAndControlCharsRejected(t *testing.T) {
	srv := NewSignalingServer(time.Minute)
	srv.preJoinTimeout = 180 * time.Millisecond
	ts := httptest.NewServer(srv.Handler())
	defer ts.Close()
	addr := strings.TrimPrefix(ts.URL, "http://")

	// 1. Control characters in peerId must be rejected
	c1, err := dialWebSocket(addr, "/ws")
	if err != nil {
		t.Fatalf("dial c1: %v", err)
	}
	defer c1.Close()
	sendJSON(t, c1, SignalEnvelope{Type: "create_room", PeerID: "bad\npeer"})
	if resp := readJSON(t, c1); resp.Type != "error" {
		t.Fatalf("expected error for peerId with newline, got %+v", resp)
	}

	// 2. Repeated invalid pre-join JSON messages must NOT extend preJoinTimeout or stay open past error cap
	c2, err := dialWebSocket(addr, "/ws")
	if err != nil {
		t.Fatalf("dial c2: %v", err)
	}
	defer c2.Close()
	c2.SetReadTimeout(400 * time.Millisecond)
	closed := false
	for i := 0; i < 12; i++ {
		if err := c2.WriteText([]byte(`{"type":"noop"}`)); err != nil {
			closed = true
			break
		}
		if _, err := c2.ReadText(MaxMessageBytes); err != nil {
			var ne net.Error
			if errors.As(err, &ne) && ne.Timeout() {
				t.Fatalf("read timed out instead of the server closing the spamming socket")
			}
			closed = true
			break
		}
		time.Sleep(35 * time.Millisecond)
	}
	if !closed {
		expectPeerClose(t, c2, 400*time.Millisecond, true)
	}
}

func TestHealthzRateLimitingAndRoomCodeGeneration(t *testing.T) {
	srv := NewSignalingServer(time.Minute)
	srv.connLimiter = newIPRateLimiter(2, 0.01, func() time.Time { return srv.nowFunc() })
	ts := httptest.NewServer(srv.Handler())
	defer ts.Close()

	for i := 0; i < 2; i++ {
		resp, err := http.Get(ts.URL + "/healthz")
		if err != nil {
			t.Fatalf("healthz %d: %v", i, err)
		}
		resp.Body.Close()
		if resp.StatusCode != http.StatusOK {
			t.Fatalf("expected 200 on healthz %d, got %d", i, resp.StatusCode)
		}
	}
	resp, err := http.Get(ts.URL + "/healthz")
	if err != nil {
		t.Fatalf("healthz 3: %v", err)
	}
	resp.Body.Close()
	if resp.StatusCode != http.StatusTooManyRequests {
		t.Fatalf("expected 429 on rate-limited /healthz, got %d", resp.StatusCode)
	}

	code, err := generateRoomCode()
	if err != nil || len(code) != 6 {
		t.Fatalf("expected valid 6-char room code, got %q err=%v", code, err)
	}
}

func TestStarHostTokenAuthDelistAndRejoinAndFragmentedText(t *testing.T) {
	srv := NewSignalingServer(time.Minute)
	ts := httptest.NewServer(srv.Handler())
	defer ts.Close()
	addr := strings.TrimPrefix(ts.URL, "http://")

	// 1. Create public Star room -> receives hostToken
	host, err := dialWebSocket(addr, "/ws")
	if err != nil {
		t.Fatalf("dial host: %v", err)
	}
	sendJSON(t, host, SignalEnvelope{
		Type:     "create_room",
		PeerID:   "star-host",
		Topology: TopologyStar,
		MaxPeers: 4,
		IsPublic: true,
		PresetID: "spades",
		HostName: "Host",
	})
	created := readJSON(t, host)
	if created.Type != "room_created" || created.HostToken == "" {
		t.Fatalf("expected room_created with hostToken, got %+v", created)
	}

	guest, err := dialWebSocket(addr, "/ws")
	if err != nil {
		t.Fatalf("dial guest: %v", err)
	}
	defer guest.Close()
	sendJSON(t, guest, SignalEnvelope{Type: "join_room", Room: created.Room, PeerID: "star-guest"})
	_ = readJSON(t, guest)
	_ = readJSON(t, host) // peer_joined

	listedCodes := func() []string {
		t.Helper()
		resp, err := http.Get(ts.URL + "/rooms")
		if err != nil {
			t.Fatalf("GET /rooms: %v", err)
		}
		defer resp.Body.Close()
		if resp.StatusCode != http.StatusOK {
			t.Fatalf("GET /rooms: status %d", resp.StatusCode)
		}
		var listed struct {
			Rooms []PublicRoomInfo `json:"rooms"`
		}
		if err := json.NewDecoder(resp.Body).Decode(&listed); err != nil {
			t.Fatalf("decode /rooms: %v", err)
		}
		codes := make([]string, 0, len(listed.Rooms))
		for _, r := range listed.Rooms {
			codes = append(codes, r.Room)
		}
		return codes
	}
	if codes := listedCodes(); len(codes) != 1 || codes[0] != created.Room {
		t.Fatalf("expected the public Star room %s to be listed while its host is there, got %v", created.Room, codes)
	}

	// Host disconnects -> room must immediately vanish from GET /rooms
	_ = host.Close()
	left := readJSON(t, guest)
	if left.Type != "peer_left" || !left.HostLeft {
		t.Fatalf("expected peer_left with hostLeft=true, got %+v", left)
	}
	if codes := listedCodes(); len(codes) != 0 {
		t.Fatalf("expected hostless Star room to be delisted, got %v", codes)
	}

	// Unauthenticated attacker trying to reclaim departed hostID must be rejected
	impostor, err := dialWebSocket(addr, "/ws")
	if err != nil {
		t.Fatalf("dial impostor: %v", err)
	}
	defer impostor.Close()
	sendJSON(t, impostor, SignalEnvelope{Type: "join_room", Room: created.Room, PeerID: "star-host", HostToken: "wrong-token"})
	impErr := readJSON(t, impostor)
	if impErr.Type != "error" || !strings.Contains(impErr.Error, "hostToken") {
		t.Fatalf("expected hostToken rejection for impostor, got %+v", impErr)
	}

	// Legitimate host rejoins with hostToken -> succeeds and notifies waiting guest
	host2, err := dialWebSocket(addr, "/ws")
	if err != nil {
		t.Fatalf("dial host2: %v", err)
	}
	defer host2.Close()
	sendJSON(t, host2, SignalEnvelope{Type: "join_room", Room: created.Room, PeerID: "star-host", HostToken: created.HostToken})
	rejoined := readJSON(t, host2)
	if rejoined.Type != "room_joined" || rejoined.HostID != "star-host" {
		t.Fatalf("expected host rejoin success, got %+v", rejoined)
	}
	guestNotif := readJSON(t, guest)
	if guestNotif.Type != "peer_joined" || guestNotif.PeerID != "star-host" {
		t.Fatalf("expected waiting Star guest to receive peer_joined on host rejoin, got %+v", guestNotif)
	}
	// A public room is listed again once its host is back.
	if codes := listedCodes(); len(codes) != 1 || codes[0] != created.Room {
		t.Fatalf("expected the reclaimed public room %s to be listed again, got %v", created.Room, codes)
	}

	// 2. Fragmented RFC 6455 text message (FIN=0 text + FIN=1 continuation) is accepted
	fragClient, err := dialWebSocket(addr, "/ws")
	if err != nil {
		t.Fatalf("dial fragClient: %v", err)
	}
	defer fragClient.Close()
	part1 := []byte(`{"type":"create_room",`)
	part2 := []byte(`"peerId":"frag-host"}`)
	// Write masked FIN=0 text frame, then masked FIN=1 continuation frame
	writeRawMasked := func(fin bool, opcode byte, payload []byte) {
		first := opcode & 0x0F
		if fin {
			first |= 0x80
		}
		mask := [4]byte{0x12, 0x34, 0x56, 0x78}
		buf := make([]byte, 0, 2+4+len(payload))
		buf = append(buf, first, 0x80|byte(len(payload)))
		buf = append(buf, mask[:]...)
		for i, b := range payload {
			buf = append(buf, b^mask[i%4])
		}
		if _, err := fragClient.conn.Write(buf); err != nil {
			t.Fatalf("write raw fragment: %v", err)
		}
	}
	writeRawMasked(false, opTextFrame, part1)
	writeRawMasked(true, opContinuationFrame, part2)
	fragResp := readJSON(t, fragClient)
	if fragResp.Type != "room_created" || fragResp.PeerID != "frag-host" {
		t.Fatalf("expected fragmented create_room to succeed, got %+v", fragResp)
	}
}

func TestAllowedOriginsParsing(t *testing.T) {
	got := parseAllowedOrigins("")
	if !got["https://senorsunday.github.io"] || len(got) != 1 {
		t.Fatalf("default allowlist should hold only the Pages origin, got %v", got)
	}
	got = parseAllowedOrigins(" https://a.example/ , http://localhost:8080,*,null ")
	if !got["https://a.example"] || !got["http://localhost:8080"] || got["*"] || got["null"] || len(got) != 2 {
		t.Fatalf("unexpected allowlist %v", got)
	}
}

// A socket that tries to move to a room that refuses it keeps its current room, and nobody is told it left.
func TestFailedRoomChangeKeepsTheCurrentRoom(t *testing.T) {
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
	guest, err := dialWebSocket(addr, "/ws")
	if err != nil {
		t.Fatalf("dial guest: %v", err)
	}
	defer guest.Close()
	sendJSON(t, guest, SignalEnvelope{Type: "join_room", Room: code, PeerID: "guest"})
	_ = readJSON(t, guest)
	_ = readJSON(t, host) // peer_joined

	sendJSON(t, host, SignalEnvelope{Type: "join_room", Room: "NOPE22", PeerID: "host"})
	if e := readJSON(t, host); e.Type != "error" || !strings.Contains(e.Error, "not found") {
		t.Fatalf("expected room not found, got %+v", e)
	}
	// The host is still in its room: a relay from it reaches the guest, with no peer_left first.
	sendJSON(t, host, SignalEnvelope{Type: "relay", Payload: json.RawMessage(`"still here"`)})
	if got := readJSON(t, guest); got.Type != "relay" {
		t.Fatalf("expected the host's relay after its failed move, got %+v", got)
	}
}

// An empty room keeps its whole reconnect grace even if it was nearly idle when its last peer left.
func TestEmptyRoomGetsItsFullReconnectGrace(t *testing.T) {
	clock := newFakeClock(time.Now())
	sig := NewSignalingServer(time.Minute)
	sig.nowFunc = clock.Now
	ts := httptest.NewServer(sig.Handler())
	defer ts.Close()
	addr := strings.TrimPrefix(ts.URL, "http://")

	host, err := dialWebSocket(addr, "/ws")
	if err != nil {
		t.Fatalf("dial host: %v", err)
	}
	sendJSON(t, host, SignalEnvelope{Type: "create_room", PeerID: "host"})
	created := readJSON(t, host)
	clock.Advance(50 * time.Second) // 10s before the idle TTL
	_ = host.Close()
	deadline := time.Now().Add(2 * time.Second)
	for {
		sig.mu.Lock()
		empty := len(sig.rooms[created.Room].peers) == 0
		sig.mu.Unlock()
		if empty {
			break
		}
		// Advancing the clock before the server has detached the host would test the occupied-room
		// TTL, not the reconnect grace: fail here, saying why.
		if time.Now().After(deadline) {
			t.Fatalf("the server didn't detach the closed host within 2s")
		}
		time.Sleep(10 * time.Millisecond)
	}
	clock.Advance(30 * time.Second) // past the idle TTL, well inside the two-minute grace

	back, err := dialWebSocket(addr, "/ws")
	if err != nil {
		t.Fatalf("dial back: %v", err)
	}
	defer back.Close()
	sendJSON(t, back, SignalEnvelope{Type: "join_room", Room: created.Room, PeerID: "host", HostToken: created.HostToken})
	if got := readJSON(t, back); got.Type != "room_joined" {
		t.Fatalf("expected the host to reclaim its empty room within the grace, got %+v", got)
	}
}
