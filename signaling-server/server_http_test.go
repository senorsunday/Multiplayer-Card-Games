package main

import (
	"encoding/json"
	"fmt"
	"net/http"
	"net/http/httptest"
	"strings"
	"testing"
	"time"
)

var httpEndpoints = []string{"/healthz", "/metrics", "/ice-servers", "/rooms"}

func request(h http.Handler, method, path string) *httptest.ResponseRecorder {
	rec := httptest.NewRecorder()
	h.ServeHTTP(rec, httptest.NewRequest(method, path, nil))
	return rec
}

func TestEveryEndpointIsReadOnlyRateLimitedAndNeverCached(t *testing.T) {
	for _, path := range httpEndpoints {
		t.Run(path, func(t *testing.T) {
			srv := NewSignalingServer(time.Minute)
			srv.connLimiter = newIPRateLimiter(2, 0, srv.nowFunc)
			h := srv.Handler()

			for _, method := range []string{http.MethodPost, http.MethodPut, http.MethodDelete} {
				if got := request(h, method, path).Code; got != http.StatusMethodNotAllowed {
					t.Fatalf("%s: got %d, want 405", method, got)
				}
			}
			// Refused methods used none of the two allowed requests.
			for _, method := range []string{http.MethodGet, http.MethodHead} {
				rec := request(h, method, path)
				if rec.Code != http.StatusOK {
					t.Fatalf("%s: got %d, want 200", method, rec.Code)
				}
				for header, want := range map[string]string{
					"Content-Type":           "application/json",
					"Cache-Control":          "no-store",
					"X-Content-Type-Options": "nosniff",
					"X-Frame-Options":        "DENY",
				} {
					if got := rec.Header().Get(header); got != want {
						t.Fatalf("%s: %s = %q, want %q", method, header, got, want)
					}
				}
			}
			if got := request(h, http.MethodGet, path).Code; got != http.StatusTooManyRequests {
				t.Fatalf("third request: got %d, want 429", got)
			}
			if got := srv.totalRateLimited.Load(); got != 1 {
				t.Fatalf("totalRateLimited = %d, want 1", got)
			}
		})
	}
}

func TestSettingsComeFromTheEnvironmentAndBadValuesKeepTheDefaults(t *testing.T) {
	if got := NewSignalingServer(0).roomTTL; got != DefaultRoomTTL {
		t.Fatalf("roomTTL for 0 = %v, want the default %v", got, DefaultRoomTTL)
	}
	cases := []struct {
		key, value string
		read       func(*SignalingServer) any
		want       any
	}{
		{"MAX_ROOMS", " 12 ", func(s *SignalingServer) any { return s.maxRooms }, 12},
		{"MAX_ROOMS", "0", func(s *SignalingServer) any { return s.maxRooms }, DefaultMaxRooms},
		{"MAX_CONNS", "7", func(s *SignalingServer) any { return s.maxConns }, 7},
		{"MAX_CONNS", "many", func(s *SignalingServer) any { return s.maxConns }, DefaultMaxConns},
		{"MAX_CONNS_PER_IP", "3", func(s *SignalingServer) any { return s.maxConnsPerIP }, 3},
		{"MAX_CONNS_PER_IP", "-3", func(s *SignalingServer) any { return s.maxConnsPerIP }, DefaultMaxConnsPerIP},
		{"TURN_CREDENTIAL_TTL_SECONDS", "60", func(s *SignalingServer) any { return s.turnCredTTL }, time.Minute},
		{"TURN_CREDENTIAL_TTL_SECONDS", "59", func(s *SignalingServer) any { return s.turnCredTTL }, DefaultTurnTTL},
		{"TURN_CREDENTIAL_TTL_SECONDS", "86401", func(s *SignalingServer) any { return s.turnCredTTL }, DefaultTurnTTL},
		{"TRUST_X_FORWARDED_FOR", "TRUE", func(s *SignalingServer) any { return s.trustXFF }, true},
		{"TRUST_X_FORWARDED_FOR", "1", func(s *SignalingServer) any { return s.trustXFF }, false},
		{"TRUST_FLY_CLIENT_IP", "true", func(s *SignalingServer) any { return s.trustFlyIP }, true},
	}
	for _, c := range cases {
		t.Run(c.key+"="+c.value, func(t *testing.T) {
			t.Setenv(c.key, c.value)
			if got := c.read(NewSignalingServer(time.Minute)); got != c.want {
				t.Fatalf("got %v, want %v", got, c.want)
			}
		})
	}
}

func TestStaticTurnCredentialsAreListedOnlyWhenOptedIn(t *testing.T) {
	t.Setenv("STUN_URLS", " stun:a.example:3478 , ,stun:b.example:3478")
	t.Setenv("TURN_URL", "turn:turn.example:3478")
	t.Setenv("TURN_USERNAME", "user")
	t.Setenv("TURN_CREDENTIAL", "pass")

	servers := loadIceServersFromEnv()
	if len(servers) != 1 || strings.Join(servers[0].URLs, "|") != "stun:a.example:3478|stun:b.example:3478" {
		t.Fatalf("without opt-in only the STUN list may show, got %+v", servers)
	}

	t.Setenv("ALLOW_PUBLIC_STATIC_TURN", "true")
	servers = loadIceServersFromEnv()
	if len(servers) != 2 || servers[1].Username != "user" || servers[1].Credential != "pass" || servers[1].URLs[0] != "turn:turn.example:3478" {
		t.Fatalf("opt-in must list the static TURN server, got %+v", servers)
	}

	// A shared secret means short-lived credentials, so the static ones stay private even when opted in.
	t.Setenv("TURN_SHARED_SECRET", "secret")
	if servers = loadIceServersFromEnv(); len(servers) != 1 {
		t.Fatalf("a shared secret must hide the static credentials, got %+v", servers)
	}
}

func TestClientIPUsesOnlyTheProxyHopItTrusts(t *testing.T) {
	cases := []struct {
		name          string
		fly, xff      bool
		flyIP, remote string
		forwarded     []string
		want          string
	}{
		{name: "headers ignored by default", flyIP: "1.1.1.1", forwarded: []string{"2.2.2.2"}, remote: "9.9.9.9:5", want: "9.9.9.9"},
		{name: "last forwarded entry wins", xff: true, forwarded: []string{"6.6.6.6, 7.7.7.7", "8.8.8.8"}, remote: "9.9.9.9:5", want: "8.8.8.8"},
		{name: "blank last entry falls back", xff: true, forwarded: []string{"6.6.6.6, "}, remote: "9.9.9.9:5", want: "9.9.9.9"},
		{name: "no forwarded header falls back", xff: true, remote: "9.9.9.9:5", want: "9.9.9.9"},
		{name: "blank fly header falls back", fly: true, flyIP: "  ", remote: "9.9.9.9:5", want: "9.9.9.9"},
		{name: "ipv6", remote: "[2001:db8::1]:443", want: "2001:db8::1"},
		{name: "address without a port", remote: "pipe", want: "pipe"},
	}
	for _, c := range cases {
		t.Run(c.name, func(t *testing.T) {
			srv := NewSignalingServer(time.Minute)
			srv.trustFlyIP, srv.trustXFF = c.fly, c.xff
			r := httptest.NewRequest(http.MethodGet, "/healthz", nil)
			r.RemoteAddr = c.remote
			r.Header.Set("Fly-Client-IP", c.flyIP)
			for _, f := range c.forwarded {
				r.Header.Add("X-Forwarded-For", f)
			}
			if got := srv.extractClientIP(r); got != c.want {
				t.Fatalf("got %q, want %q", got, c.want)
			}
		})
	}
}

func TestRateLimiterRefillsUpToItsBurstAndForgetsIdleClients(t *testing.T) {
	var none *ipRateLimiter
	if !none.Allow("x") {
		t.Fatal("no limiter must allow everything")
	}
	none.PruneStale(time.Second)

	clock := newFakeClock(time.Unix(1000, 0))
	l := newIPRateLimiter(2, 1, clock.Now)
	allowed := func(key string, tries int) (n int) {
		for i := 0; i < tries; i++ {
			if l.Allow(key) {
				n++
			}
		}
		return n
	}
	if got := allowed("a", 5); got != 2 {
		t.Fatalf("burst allowed %d, want 2", got)
	}
	if got := allowed("b", 1); got != 1 {
		t.Fatal("one client's requests must not use up another's")
	}
	clock.Advance(time.Second)
	if got := allowed("a", 5); got != 1 {
		t.Fatalf("one second refilled %d, want 1", got)
	}
	clock.Advance(time.Hour)
	if got := allowed("a", 5); got != 2 {
		t.Fatalf("a long wait refilled %d, want no more than the burst of 2", got)
	}
	l.PruneStale(time.Minute)
	if _, kept := l.buckets["b"]; kept || len(l.buckets) != 1 {
		t.Fatalf("pruning must drop only the idle client, left %d", len(l.buckets))
	}
}

func TestRateLimiterNeverHoldsMoreThanItsMaximumClients(t *testing.T) {
	clock := newFakeClock(time.Unix(1000, 0))
	l := newIPRateLimiter(1, 0, clock.Now)
	for i := 0; i < maxRateLimiterBuckets; i++ {
		l.Allow(fmt.Sprint("busy-", i))
	}
	if !l.Allow("newcomer") || len(l.buckets) != maxRateLimiterBuckets {
		t.Fatalf("a full table must make room for one newcomer, holds %d", len(l.buckets))
	}
	clock.Advance(6 * time.Minute)
	if !l.Allow("later") || len(l.buckets) != 1 {
		t.Fatalf("a full table of idle clients must be cleared, holds %d", len(l.buckets))
	}
}

func TestRoomsListHidesFullStaleAndHostlessRoomsAndCapsAt200(t *testing.T) {
	now := time.Unix(100_000, 0)
	srv := NewSignalingServer(time.Minute)
	srv.nowFunc = func() time.Time { return now }
	add := func(code string, change func(*room)) {
		rm := &room{
			code: code, hostID: "host", topology: TopologyMesh, maxPeers: 4, isPublic: true, lastActive: now,
			peers: map[string]*wsConn{"host": nil},
		}
		if change != nil {
			change(rm)
		}
		srv.rooms[code] = rm
	}
	list := func() []PublicRoomInfo {
		var body struct{ Rooms []PublicRoomInfo }
		if err := json.Unmarshal(request(srv.Handler(), http.MethodGet, "/rooms").Body.Bytes(), &body); err != nil {
			t.Fatal(err)
		}
		return body.Rooms
	}

	add("OPEN", nil)
	add("PRIVATE", func(r *room) { r.isPublic = false })
	add("FULL", func(r *room) { r.maxPeers = 1 })
	add("STALE", func(r *room) { r.lastActive = now.Add(-2 * time.Minute) })
	add("HOSTLESS", func(r *room) { r.peers = map[string]*wsConn{"guest": nil} })
	if got := list(); len(got) != 1 || got[0].Room != "OPEN" || got[0].Players != 1 || got[0].MaxPeers != 4 {
		t.Fatalf("only the open room may be listed, got %+v", got)
	}

	for i := 0; i < 250; i++ {
		add(fmt.Sprintf("R%03d", i), nil)
	}
	got := list()
	if len(got) != 200 || got[0].Room != "OPEN" || got[199].Room != "R198" {
		t.Fatalf("want the first 200 rooms by code, got %d (%s..%s)", len(got), got[0].Room, got[len(got)-1].Room)
	}
}

func TestRoomFieldsAreClampedAndCleaned(t *testing.T) {
	for in, want := range map[int]int{
		-1: MaxPeersPerRoom, 0: MaxPeersPerRoom, 1: MinPeersPerRoom, 5: 5, MaxPeersPerRoom + 1: MaxPeersPerRoom,
	} {
		if got := clampMaxPeers(in); got != want {
			t.Errorf("clampMaxPeers(%d) = %d, want %d", in, got, want)
		}
	}
	for _, c := range []struct {
		in   string
		max  int
		want string
	}{
		{"  Ana  ", 10, "Ana"},
		{"A\x00n\na", 10, "Ana"},
		{"日本語カード", 3, "日本語"},
		{"abc def", 4, "abc"},
	} {
		if got := trimField(c.in, c.max); got != c.want {
			t.Errorf("trimField(%q, %d) = %q, want %q", c.in, c.max, got, c.want)
		}
	}
}
