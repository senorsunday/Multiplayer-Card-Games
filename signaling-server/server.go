package main

import (
	"crypto/ed25519"
	"crypto/hmac"
	"crypto/rand"
	"crypto/sha1"
	"crypto/subtle"
	"encoding/base64"
	"encoding/hex"
	"encoding/json"
	"fmt"
	"math/big"
	"net"
	"net/http"
	"os"
	"sort"
	"strconv"
	"strings"
	"sync"
	"sync/atomic"
	"time"
	"unicode"
)

const (
	MaxPeersPerRoom   = 32
	MinPeersPerRoom   = 2
	DefaultMaxRooms   = 2000
	MaxMessageBytes   = 256 * 1024
	DefaultRoomTTL    = 60 * time.Minute
	DefaultConnBurst  = 60.0
	DefaultConnRefill = 20.0
	DefaultMsgBurst   = 120.0
	DefaultMsgRefill  = 40.0
	TopologyMesh      = "mesh"
	TopologyStar      = "star"
	roomCodeChars     = "ABCDEFGHJKLMNPQRSTUVWXYZ23456789" // Excludes ambiguous 0/O/1/I
)

type SignalEnvelope struct {
	Type      string          `json:"type"`                // create_room | join_room | transfer_host | relay | room_created | room_joined | peer_joined | peer_left | host_changed | error
	Room      string          `json:"room,omitempty"`      // 6-char Room Code
	PeerID    string          `json:"peerId,omitempty"`    // Sender's peer ID
	HostID    string          `json:"hostId,omitempty"`    // Room creator's peer ID
	HostToken string          `json:"hostToken,omitempty"` // Secret token issued to room creator to authenticate Star host reclaim
	Proof     string          `json:"proof,omitempty"`     // On join_room: signature that shows the sender owns peerId
	Target    string          `json:"target,omitempty"`    // Destination peer ID for relay, or the new host for transfer_host
	Topology  string          `json:"topology,omitempty"`  // mesh | star
	MaxPeers  int             `json:"maxPeers,omitempty"`  // Optional room capacity (2..32)
	Payload   json.RawMessage `json:"payload,omitempty"`   // Opaque E2E-encrypted relay payload
	Peers     []string        `json:"peers,omitempty"`     // Peer IDs currently in room
	IsPublic  bool            `json:"public,omitempty"`    // Opt-in public room listing on GET /rooms
	PresetID  string          `json:"presetId,omitempty"`  // Optional game preset ID for public discovery
	HostName  string          `json:"hostName,omitempty"`  // Optional host display name for public discovery
	HostLeft  bool            `json:"hostLeft,omitempty"`  // Set on peer_left if host disconnected
	Error     string          `json:"error,omitempty"`
}

type PublicRoomInfo struct {
	Room     string `json:"room"`
	PresetID string `json:"presetId,omitempty"`
	HostName string `json:"hostName,omitempty"`
	Players  int    `json:"players"`
	MaxPeers int    `json:"maxPeers"`
	Topology string `json:"topology"`
}

type IceServerConfig struct {
	URLs       []string `json:"urls"`
	Username   string   `json:"username,omitempty"`
	Credential string   `json:"credential,omitempty"`
}

type tokenBucket struct {
	tokens     float64
	lastRefill time.Time
}

const maxRateLimiterBuckets = 10000

type ipRateLimiter struct {
	mu           sync.Mutex
	buckets      map[string]*tokenBucket
	burst        float64
	refillPerSec float64
	nowFunc      func() time.Time
}

func newIPRateLimiter(burst, refillPerSec float64, nowFunc func() time.Time) *ipRateLimiter {
	return &ipRateLimiter{
		buckets:      make(map[string]*tokenBucket),
		burst:        burst,
		refillPerSec: refillPerSec,
		nowFunc:      nowFunc,
	}
}

func (l *ipRateLimiter) Allow(key string) bool {
	if l == nil || l.burst <= 0 {
		return true
	}
	l.mu.Lock()
	defer l.mu.Unlock()
	now := l.nowFunc()
	b, ok := l.buckets[key]
	if !ok {
		if len(l.buckets) >= maxRateLimiterBuckets {
			for k, existing := range l.buckets {
				if now.Sub(existing.lastRefill) > 5*time.Minute {
					delete(l.buckets, k)
				}
			}
			if len(l.buckets) >= maxRateLimiterBuckets {
				for k := range l.buckets {
					delete(l.buckets, k)
					break
				}
			}
		}
		l.buckets[key] = &tokenBucket{tokens: l.burst - 1.0, lastRefill: now}
		return true
	}
	elapsed := now.Sub(b.lastRefill).Seconds()
	if elapsed > 0 {
		b.tokens += elapsed * l.refillPerSec
		if b.tokens > l.burst {
			b.tokens = l.burst
		}
		b.lastRefill = now
	}
	if b.tokens < 1.0 {
		return false
	}
	b.tokens -= 1.0
	return true
}

func (l *ipRateLimiter) PruneStale(maxIdle time.Duration) {
	if l == nil {
		return
	}
	l.mu.Lock()
	defer l.mu.Unlock()
	now := l.nowFunc()
	for k, b := range l.buckets {
		if now.Sub(b.lastRefill) > maxIdle {
			delete(l.buckets, k)
		}
	}
}

type room struct {
	code       string
	hostID     string
	hostToken  string
	topology   string
	maxPeers   int
	wantPublic bool
	isPublic   bool
	presetID   string
	hostName   string
	peers      map[string]*wsConn
	lastActive time.Time
	// emptySince is set when the last socket leaves. The room stays (unlisted) for
	// EmptyRoomReconnectGrace so a host or guest that briefly lost connectivity can rejoin.
	emptySince time.Time
}

func (rm *room) acceptsHostToken(token string) bool {
	return rm.hostToken != "" && len(token) == len(rm.hostToken) &&
		subtle.ConstantTimeCompare([]byte(token), []byte(rm.hostToken)) == 1
}

// EmptyRoomReconnectGrace is how long a room with no sockets is kept for reconnects.
const EmptyRoomReconnectGrace = 2 * time.Minute

// roomExpired reports whether a room should be removed: idle past the TTL, or empty past the reconnect grace.
func (s *SignalingServer) roomExpired(rm *room, now time.Time) bool {
	// An empty room gets its whole reconnect grace, even if it was nearly idle when the last peer left.
	if len(rm.peers) == 0 && !rm.emptySince.IsZero() {
		return now.Sub(rm.emptySince) > EmptyRoomReconnectGrace
	}
	return now.Sub(rm.lastActive) > s.roomTTL
}

const (
	DefaultMaxConns      = 4096
	DefaultMaxConnsPerIP = 64
	DefaultPreJoinTTL    = 30 * time.Second
	DefaultAliveWithin   = 3 * time.Second
	DefaultProbeTimeout  = 5 * time.Second
	DefaultTurnTTL       = 3600 * time.Second
	maxHTTPBodyBytes     = 4096
)

type SignalingServer struct {
	mu               sync.Mutex
	rooms            map[string]*room
	roomTTL          time.Duration
	preJoinTimeout   time.Duration
	aliveWithin      time.Duration // a socket heard from this recently needs no probe (see replaceDeadPeer)
	probeTimeout     time.Duration
	maxRooms         int
	maxConns         int
	maxConnsPerIP    int
	activeConns      int
	connsByIP        map[string]int
	metricsToken     string
	trustXFF         bool
	trustFlyIP       bool
	nowFunc          func() time.Time
	startedAt        time.Time
	connLimiter      *ipRateLimiter
	msgLimiter       *ipRateLimiter
	iceServers       []IceServerConfig
	turnURL          string
	turnSharedSecret string
	turnCredTTL      time.Duration

	totalRoomsCreated   atomic.Int64
	totalMessagesRelay  atomic.Int64
	totalRateLimited    atomic.Int64
	totalExpiredCleaned atomic.Int64
}

func NewSignalingServer(roomTTL time.Duration) *SignalingServer {
	if roomTTL <= 0 {
		roomTTL = DefaultRoomTTL
	}
	maxRooms := DefaultMaxRooms
	if raw := strings.TrimSpace(os.Getenv("MAX_ROOMS")); raw != "" {
		if parsed, err := strconv.Atoi(raw); err == nil && parsed > 0 {
			maxRooms = parsed
		}
	}
	maxConns := DefaultMaxConns
	if raw := strings.TrimSpace(os.Getenv("MAX_CONNS")); raw != "" {
		if parsed, err := strconv.Atoi(raw); err == nil && parsed > 0 {
			maxConns = parsed
		}
	}
	maxConnsPerIP := DefaultMaxConnsPerIP
	if raw := strings.TrimSpace(os.Getenv("MAX_CONNS_PER_IP")); raw != "" {
		if parsed, err := strconv.Atoi(raw); err == nil && parsed > 0 {
			maxConnsPerIP = parsed
		}
	}
	turnTTL := DefaultTurnTTL
	if raw := strings.TrimSpace(os.Getenv("TURN_CREDENTIAL_TTL_SECONDS")); raw != "" {
		if parsed, err := strconv.Atoi(raw); err == nil && parsed >= 60 && parsed <= 86400 {
			turnTTL = time.Duration(parsed) * time.Second
		}
	}
	nowFn := time.Now
	s := &SignalingServer{
		rooms:            make(map[string]*room),
		roomTTL:          roomTTL,
		preJoinTimeout:   DefaultPreJoinTTL,
		aliveWithin:      DefaultAliveWithin,
		probeTimeout:     DefaultProbeTimeout,
		maxRooms:         maxRooms,
		maxConns:         maxConns,
		maxConnsPerIP:    maxConnsPerIP,
		connsByIP:        make(map[string]int),
		metricsToken:     strings.TrimSpace(os.Getenv("METRICS_TOKEN")),
		trustXFF:         strings.EqualFold(strings.TrimSpace(os.Getenv("TRUST_X_FORWARDED_FOR")), "true"),
		trustFlyIP:       strings.TrimSpace(os.Getenv("FLY_APP_NAME")) != "" || strings.EqualFold(strings.TrimSpace(os.Getenv("TRUST_FLY_CLIENT_IP")), "true"),
		nowFunc:          nowFn,
		startedAt:        nowFn(),
		iceServers:       loadIceServersFromEnv(),
		turnURL:          strings.TrimSpace(os.Getenv("TURN_URL")),
		turnSharedSecret: strings.TrimSpace(os.Getenv("TURN_SHARED_SECRET")),
		turnCredTTL:      turnTTL,
	}
	s.connLimiter = newIPRateLimiter(DefaultConnBurst, DefaultConnRefill, func() time.Time { return s.nowFunc() })
	s.msgLimiter = newIPRateLimiter(DefaultMsgBurst, DefaultMsgRefill, func() time.Time { return s.nowFunc() })
	return s
}

func setSecurityHeaders(w http.ResponseWriter) {
	w.Header().Set("Content-Type", "application/json")
	w.Header().Set("X-Content-Type-Options", "nosniff")
	w.Header().Set("X-Frame-Options", "DENY")
	w.Header().Set("Referrer-Policy", "no-referrer")
	w.Header().Set("Cache-Control", "no-store")
}

func loadIceServersFromEnv() []IceServerConfig {
	stunRaw := strings.TrimSpace(os.Getenv("STUN_URLS"))
	var stunURLs []string
	if stunRaw == "" {
		stunURLs = []string{
			"stun:stun.l.google.com:19302",
			"stun:stun1.l.google.com:19302",
		}
	} else {
		for _, u := range strings.Split(stunRaw, ",") {
			if trimmed := strings.TrimSpace(u); trimmed != "" {
				stunURLs = append(stunURLs, trimmed)
			}
		}
	}
	servers := []IceServerConfig{{URLs: stunURLs}}
	// Never expose reusable static TURN credentials on unauthenticated /ice-servers by default.
	// Operators should configure TURN_SHARED_SECRET for short-lived coturn HMAC REST credentials,
	// or explicitly opt in via ALLOW_PUBLIC_STATIC_TURN=true for dedicated public TURN instances.
	if turnURL := strings.TrimSpace(os.Getenv("TURN_URL")); turnURL != "" &&
		strings.TrimSpace(os.Getenv("TURN_SHARED_SECRET")) == "" &&
		strings.EqualFold(strings.TrimSpace(os.Getenv("ALLOW_PUBLIC_STATIC_TURN")), "true") {
		servers = append(servers, IceServerConfig{
			URLs:       []string{turnURL},
			Username:   strings.TrimSpace(os.Getenv("TURN_USERNAME")),
			Credential: strings.TrimSpace(os.Getenv("TURN_CREDENTIAL")),
		})
	}
	return servers
}

func (s *SignalingServer) buildIceServersForRequest() []IceServerConfig {
	out := make([]IceServerConfig, 0, len(s.iceServers)+1)
	out = append(out, s.iceServers...)
	if s.turnURL != "" && s.turnSharedSecret != "" {
		expiry := s.nowFunc().Add(s.turnCredTTL).Unix()
		nonce := make([]byte, 8)
		if _, err := rand.Read(nonce); err == nil {
			username := fmt.Sprintf("%d:%s", expiry, hex.EncodeToString(nonce))
			mac := hmac.New(sha1.New, []byte(s.turnSharedSecret))
			_, _ = mac.Write([]byte(username))
			credential := base64.StdEncoding.EncodeToString(mac.Sum(nil))
			out = append(out, IceServerConfig{
				URLs:       []string{s.turnURL},
				Username:   username,
				Credential: credential,
			})
		}
	}
	return out
}

func boundedHTTPHandler(next http.HandlerFunc) http.HandlerFunc {
	return func(w http.ResponseWriter, r *http.Request) {
		r.Body = http.MaxBytesReader(w, r.Body, maxHTTPBodyBytes)
		next(w, r)
	}
}

func (s *SignalingServer) Handler() http.Handler {
	mux := http.NewServeMux()
	mux.HandleFunc("/healthz", boundedHTTPHandler(s.handleHealth))
	mux.HandleFunc("/metrics", boundedHTTPHandler(s.handleMetrics))
	mux.HandleFunc("/ice-servers", boundedHTTPHandler(s.handleIceServers))
	mux.HandleFunc("/rooms", boundedHTTPHandler(s.handleRooms))
	mux.HandleFunc("/ws", s.handleWS)
	return mux
}

func (s *SignalingServer) handleHealth(w http.ResponseWriter, r *http.Request) {
	if r.Method != http.MethodGet && r.Method != http.MethodHead {
		http.Error(w, "method not allowed", http.StatusMethodNotAllowed)
		return
	}
	if !s.connLimiter.Allow(s.extractClientIP(r)) {
		s.totalRateLimited.Add(1)
		http.Error(w, "rate limit exceeded", http.StatusTooManyRequests)
		return
	}
	s.mu.Lock()
	count := len(s.rooms)
	s.mu.Unlock()
	setSecurityHeaders(w)
	_ = json.NewEncoder(w).Encode(map[string]any{
		"status":          "ok",
		"activeRooms":     count,
		"maxPeersPerRoom": MaxPeersPerRoom,
	})
}

func (s *SignalingServer) handleMetrics(w http.ResponseWriter, r *http.Request) {
	if r.Method != http.MethodGet && r.Method != http.MethodHead {
		http.Error(w, "method not allowed", http.StatusMethodNotAllowed)
		return
	}
	if !s.connLimiter.Allow(s.extractClientIP(r)) {
		s.totalRateLimited.Add(1)
		http.Error(w, "rate limit exceeded", http.StatusTooManyRequests)
		return
	}
	if s.metricsToken != "" {
		auth := strings.TrimSpace(r.Header.Get("Authorization"))
		expected := "Bearer " + s.metricsToken
		if len(auth) != len(expected) || subtle.ConstantTimeCompare([]byte(auth), []byte(expected)) != 1 {
			http.Error(w, "unauthorized", http.StatusUnauthorized)
			return
		}
	}
	s.mu.Lock()
	activeRooms := len(s.rooms)
	activePeers := 0
	for _, rm := range s.rooms {
		activePeers += len(rm.peers)
	}
	s.mu.Unlock()
	uptime := int64(s.nowFunc().Sub(s.startedAt).Seconds())
	if uptime < 0 {
		uptime = 0
	}
	setSecurityHeaders(w)
	_ = json.NewEncoder(w).Encode(map[string]any{
		"uptimeSeconds":            uptime,
		"activeRooms":              activeRooms,
		"activePeers":              activePeers,
		"totalRoomsCreated":        s.totalRoomsCreated.Load(),
		"totalMessagesRelayed":     s.totalMessagesRelay.Load(),
		"totalRateLimited":         s.totalRateLimited.Load(),
		"totalExpiredRoomsCleaned": s.totalExpiredCleaned.Load(),
		"maxPeersPerRoom":          MaxPeersPerRoom,
		"maxRooms":                 s.maxRooms,
	})
}

func (s *SignalingServer) handleIceServers(w http.ResponseWriter, r *http.Request) {
	if r.Method != http.MethodGet && r.Method != http.MethodHead {
		http.Error(w, "method not allowed", http.StatusMethodNotAllowed)
		return
	}
	if !s.connLimiter.Allow(s.extractClientIP(r)) {
		s.totalRateLimited.Add(1)
		http.Error(w, "rate limit exceeded", http.StatusTooManyRequests)
		return
	}
	setSecurityHeaders(w)
	_ = json.NewEncoder(w).Encode(map[string]any{
		"iceServers": s.buildIceServersForRequest(),
	})
}

func (s *SignalingServer) handleRooms(w http.ResponseWriter, r *http.Request) {
	if r.Method != http.MethodGet && r.Method != http.MethodHead {
		http.Error(w, "method not allowed", http.StatusMethodNotAllowed)
		return
	}
	if !s.connLimiter.Allow(s.extractClientIP(r)) {
		s.totalRateLimited.Add(1)
		http.Error(w, "rate limit exceeded", http.StatusTooManyRequests)
		return
	}
	now := s.nowFunc()
	s.mu.Lock()
	rooms := make([]PublicRoomInfo, 0, len(s.rooms))
	for _, rm := range s.rooms {
		if !rm.isPublic {
			continue
		}
		// A room is listed only while its host is there; a host that reclaims it is listed again.
		if _, hostActive := rm.peers[rm.hostID]; !hostActive {
			continue
		}
		if now.Sub(rm.lastActive) > s.roomTTL {
			continue
		}
		if len(rm.peers) >= rm.maxPeers {
			continue
		}
		rooms = append(rooms, PublicRoomInfo{
			Room:     rm.code,
			PresetID: rm.presetID,
			HostName: rm.hostName,
			Players:  len(rm.peers),
			MaxPeers: rm.maxPeers,
			Topology: rm.topology,
		})
	}
	s.mu.Unlock()
	sort.Slice(rooms, func(i, j int) bool {
		return rooms[i].Room < rooms[j].Room
	})
	if len(rooms) > 200 {
		rooms = rooms[:200]
	}
	setSecurityHeaders(w)
	_ = json.NewEncoder(w).Encode(map[string]any{
		"rooms": rooms,
	})
}

func (s *SignalingServer) CleanupExpiredRooms() int {
	s.mu.Lock()
	now := s.nowFunc()
	removed := 0
	for code, rm := range s.rooms {
		if s.roomExpired(rm, now) {
			for _, conn := range rm.peers {
				_ = conn.Close()
			}
			delete(s.rooms, code)
			removed++
		}
	}
	s.mu.Unlock()
	if removed > 0 {
		s.totalExpiredCleaned.Add(int64(removed))
	}
	s.connLimiter.PruneStale(s.roomTTL)
	s.msgLimiter.PruneStale(s.roomTTL)
	return removed
}

func (s *SignalingServer) extractClientIP(r *http.Request) string {
	// Authoritative header injected by Fly.io's edge proxy; only trust when running on Fly.io or explicitly opted in.
	if s.trustFlyIP {
		if flyIP := strings.TrimSpace(r.Header.Get("Fly-Client-IP")); flyIP != "" {
			return flyIP
		}
	}
	// TRUST_X_FORWARDED_FOR=true is only safe behind exactly one trusted reverse proxy that appends the
	// address it accepted the connection from. Earlier entries (and any inbound X-Forwarded-For header the
	// proxy merely extends) are client-controlled, so only the rightmost entry, the one written by the
	// trusted hop, is used as the rate-limit and connection-slot key.
	if s.trustXFF {
		if fwd := strings.TrimSpace(strings.Join(r.Header.Values("X-Forwarded-For"), ",")); fwd != "" {
			parts := strings.Split(fwd, ",")
			if ip := strings.TrimSpace(parts[len(parts)-1]); ip != "" {
				return ip
			}
		}
	}
	host, _, err := net.SplitHostPort(r.RemoteAddr)
	if err == nil && host != "" {
		return host
	}
	return r.RemoteAddr
}

func containsControlRune(s string) bool {
	for _, r := range s {
		if unicode.IsControl(r) {
			return true
		}
	}
	return false
}

func (s *SignalingServer) acquireConnSlot(clientIP string) (int, string) {
	s.mu.Lock()
	defer s.mu.Unlock()
	if s.maxConns > 0 && s.activeConns >= s.maxConns {
		return http.StatusServiceUnavailable, "server connection capacity reached"
	}
	if s.maxConnsPerIP > 0 && s.connsByIP[clientIP] >= s.maxConnsPerIP {
		return http.StatusTooManyRequests, "too many concurrent connections from IP"
	}
	s.activeConns++
	s.connsByIP[clientIP]++
	return 0, ""
}

func (s *SignalingServer) releaseConnSlot(clientIP string) {
	s.mu.Lock()
	defer s.mu.Unlock()
	if s.activeConns > 0 {
		s.activeConns--
	}
	if cur := s.connsByIP[clientIP]; cur <= 1 {
		delete(s.connsByIP, clientIP)
	} else {
		s.connsByIP[clientIP] = cur - 1
	}
}

func (s *SignalingServer) handleWS(w http.ResponseWriter, r *http.Request) {
	clientIP := s.extractClientIP(r)
	if !s.connLimiter.Allow(clientIP) {
		s.totalRateLimited.Add(1)
		http.Error(w, "rate limit exceeded", http.StatusTooManyRequests)
		return
	}
	if status, msg := s.acquireConnSlot(clientIP); status != 0 {
		s.totalRateLimited.Add(1)
		http.Error(w, msg, status)
		return
	}
	defer s.releaseConnSlot(clientIP)

	conn, err := upgradeWebSocket(w, r)
	if err != nil {
		return
	}
	// Enforce an absolute pre-join deadline across messages so repeated bogus frames cannot hold a slot forever.
	preJoinDeadline := time.Now().Add(s.preJoinTimeout)
	preJoinErrors := 0
	const maxPreJoinErrors = 8
	conn.SetReadTimeout(s.preJoinTimeout)
	defer func() { _ = conn.FlushAndClose() }()

	var currentRoom string
	var currentPeerID string

	defer func() {
		if currentRoom != "" && currentPeerID != "" {
			s.removePeer(currentRoom, currentPeerID, conn)
		}
	}()

	for {
		if currentRoom == "" {
			remaining := time.Until(preJoinDeadline)
			if remaining <= 0 || preJoinErrors >= maxPreJoinErrors {
				return
			}
			conn.SetReadTimeout(remaining)
		}
		raw, err := conn.ReadText(MaxMessageBytes)
		if err != nil {
			return
		}
		if !s.msgLimiter.Allow(clientIP) {
			s.totalRateLimited.Add(1)
			s.sendEnvelope(conn, SignalEnvelope{Type: "error", Error: "rate limit exceeded"})
			if currentRoom == "" {
				preJoinErrors++
			}
			continue
		}
		var env SignalEnvelope
		if err := json.Unmarshal(raw, &env); err != nil {
			s.sendEnvelope(conn, SignalEnvelope{Type: "error", Error: "malformed JSON"})
			if currentRoom == "" {
				preJoinErrors++
			}
			continue
		}

		switch env.Type {
		case "create_room":
			peerID := strings.TrimSpace(env.PeerID)
			if peerID == "" || len(peerID) > 128 || containsControlRune(peerID) {
				s.sendEnvelope(conn, SignalEnvelope{Type: "error", Error: "valid peerId required (1..128 chars)"})
				if currentRoom == "" {
					preJoinErrors++
				}
				continue
			}
			topology, errMsg := normalizeTopology(env.Topology)
			if errMsg != "" {
				s.sendEnvelope(conn, SignalEnvelope{Type: "error", Error: errMsg})
				if currentRoom == "" {
					preJoinErrors++
				}
				continue
			}
			maxPeers := clampMaxPeers(env.MaxPeers)
			// createRoom queues room_created while it still holds s.mu, so no peer_joined can overtake it.
			// The socket leaves its current room only once the new one exists.
			code, createErr := s.createRoom(peerID, topology, maxPeers, env.IsPublic, env.PresetID, env.HostName, conn, s.leaver(currentRoom, currentPeerID, conn))
			if createErr != "" {
				s.sendEnvelope(conn, SignalEnvelope{Type: "error", Error: createErr})
				preJoinErrors++
				continue
			}
			currentRoom = code
			currentPeerID = peerID
			preJoinErrors = 0
			conn.SetReadTimeout(s.roomTTL + 5*time.Minute)

		case "join_room":
			code := strings.ToUpper(strings.TrimSpace(env.Room))
			peerID := strings.TrimSpace(env.PeerID)
			if code == "" || len(code) > 16 || containsControlRune(code) || peerID == "" || len(peerID) > 128 || containsControlRune(peerID) {
				s.sendEnvelope(conn, SignalEnvelope{Type: "error", Error: "valid room and peerId required"})
				if currentRoom == "" {
					preJoinErrors++
				}
				continue
			}
			// joinRoom queues room_joined and the peer_joined notifications while it holds s.mu, so
			// membership notifications reach every socket in the order of the room transitions. The
			// socket leaves its current room only once the new one admits it.
			var leave func()
			departing := ""
			if currentRoom != code || currentPeerID != peerID {
				leave = s.leaver(currentRoom, currentPeerID, conn)
				if currentRoom == code {
					// Same room under a new identity: the old one leaves as this one joins.
					departing = currentPeerID
				}
			}
			hostToken := strings.TrimSpace(env.HostToken)
			proven := provesPeerID(code, peerID, strings.TrimSpace(env.Proof))
			joinErr := s.joinRoom(code, peerID, hostToken, proven, conn, leave, departing)
			if joinErr == errPeerActive && s.replacePeer(code, peerID, hostToken, proven, conn) {
				joinErr = s.joinRoom(code, peerID, hostToken, proven, conn, leave, departing)
			}
			if joinErr != "" {
				s.sendEnvelope(conn, SignalEnvelope{Type: "error", Room: code, Error: joinErr})
				preJoinErrors++
				continue
			}
			currentRoom = code
			currentPeerID = peerID
			preJoinErrors = 0
			conn.SetReadTimeout(s.roomTTL + 5*time.Minute)

		case "transfer_host":
			if currentRoom == "" || currentPeerID == "" {
				s.sendEnvelope(conn, SignalEnvelope{Type: "error", Error: "must join a room first"})
				preJoinErrors++
				continue
			}
			if transferErr := s.transferHost(currentRoom, currentPeerID, strings.TrimSpace(env.Target), env.HostName, conn); transferErr != "" {
				s.sendEnvelope(conn, SignalEnvelope{Type: "error", Room: currentRoom, Error: transferErr})
			}

		case "relay":
			if currentRoom == "" || currentPeerID == "" {
				s.sendEnvelope(conn, SignalEnvelope{Type: "error", Error: "must join a room first"})
				preJoinErrors++
				continue
			}
			env.Room = currentRoom
			env.PeerID = currentPeerID
			env.HostToken, env.Proof = "", "" // never anyone else's business
			s.relaySignal(currentRoom, env)

		default:
			s.sendEnvelope(conn, SignalEnvelope{Type: "error", Error: "unknown message type"})
			if currentRoom == "" {
				preJoinErrors++
			}
		}
	}
}

func normalizeTopology(raw string) (string, string) {
	t := strings.ToLower(strings.TrimSpace(raw))
	if t == "" || t == TopologyMesh {
		return TopologyMesh, ""
	}
	if t == TopologyStar {
		return TopologyStar, ""
	}
	return "", "topology must be 'mesh' or 'star'"
}

func clampMaxPeers(requested int) int {
	if requested <= 0 {
		return MaxPeersPerRoom
	}
	if requested < MinPeersPerRoom {
		return MinPeersPerRoom
	}
	if requested > MaxPeersPerRoom {
		return MaxPeersPerRoom
	}
	return requested
}

func trimField(raw string, maxRunes int) string {
	var b strings.Builder
	count := 0
	for _, r := range strings.TrimSpace(raw) {
		if unicode.IsControl(r) {
			continue
		}
		if count >= maxRunes {
			break
		}
		b.WriteRune(r)
		count++
	}
	return strings.TrimSpace(b.String())
}

// createRoom makes a room hosted by conn. leave works as in joinRoom.
func (s *SignalingServer) createRoom(peerID, topology string, maxPeers int, isPublic bool, presetID, hostName string, conn *wsConn, leave func()) (string, string) {
	s.mu.Lock()
	defer s.mu.Unlock()
	now := s.nowFunc()
	if s.maxRooms > 0 && len(s.rooms) >= s.maxRooms {
		// Evict expired rooms first before rejecting new room creation.
		for code, rm := range s.rooms {
			if s.roomExpired(rm, now) {
				for _, c := range rm.peers {
					_ = c.Close()
				}
				delete(s.rooms, code)
				s.totalExpiredCleaned.Add(1)
			}
		}
		if len(s.rooms) >= s.maxRooms {
			return "", "server busy: room capacity reached"
		}
	}
	hostToken, err := generateHostToken()
	if err != nil {
		return "", "unable to allocate host token"
	}
	for attempt := 0; attempt < 64; attempt++ {
		code, err := generateRoomCode()
		if err != nil {
			return "", "unable to allocate room code"
		}
		if _, exists := s.rooms[code]; !exists {
			if err := s.sendEnvelope(conn, SignalEnvelope{
				Type:      "room_created",
				Room:      code,
				PeerID:    peerID,
				HostID:    peerID,
				HostToken: hostToken,
				Topology:  topology,
				MaxPeers:  maxPeers,
				Peers:     []string{peerID},
			}); err != nil {
				return "", "connection closed"
			}
			if leave != nil {
				leave()
			}
			conn.provenID = false // nobody has signed for the ID in this room
			s.rooms[code] = &room{
				code:       code,
				hostID:     peerID,
				hostToken:  hostToken,
				topology:   topology,
				maxPeers:   maxPeers,
				wantPublic: isPublic,
				isPublic:   isPublic,
				presetID:   trimField(presetID, 48),
				hostName:   trimField(hostName, 36),
				peers:      map[string]*wsConn{peerID: conn},
				lastActive: now,
			}
			s.totalRoomsCreated.Add(1)
			conn.setRoom(code)
			return code, ""
		}
	}
	return "", "unable to allocate unique room code"
}

// joinRoom admits conn as peerID. leave, if set, runs (with s.mu held) only once admission is certain,
// so a socket moving between rooms keeps its old room when the new one refuses it. departing names
// this socket's own current identity in the same room, if any: admission is judged, and the roster
// and notifications built, as if it had already left, while it stays put if admission fails.
func (s *SignalingServer) joinRoom(code, peerID, hostToken string, proven bool, conn *wsConn, leave func(), departing string) string {
	s.mu.Lock()
	defer s.mu.Unlock()
	rm, exists := s.rooms[code]
	if !exists {
		return "room not found"
	}
	if s.roomExpired(rm, s.nowFunc()) {
		for _, c := range rm.peers {
			_ = c.Close()
		}
		delete(s.rooms, code)
		s.totalExpiredCleaned.Add(1)
		return "room expired"
	}
	if departing != "" {
		if c, ok := rm.peers[departing]; !ok || c != conn {
			departing = ""
		}
	}
	gone := func(id string) bool { return departing != "" && id == departing }
	if existing, already := rm.peers[peerID]; already {
		if existing != conn {
			return errPeerActive
		}
	} else {
		// Prevent unauthenticated takeover of a vacated host slot (especially in Star mode where
		// rm.hostID carries privileged routing authority).
		if peerID == rm.hostID && !rm.acceptsHostToken(hostToken) {
			return "host reclaim requires valid hostToken"
		}
		capacity := rm.maxPeers
		if peerID != rm.hostID && rm.hostID != "" {
			// Keep one seat reserved for an absent host (in both Star and Mesh rooms) so an
			// authenticated hostToken reclaim still succeeds after guests fill the other seats.
			if _, hostPresent := rm.peers[rm.hostID]; !hostPresent || gone(rm.hostID) {
				capacity--
			}
		}
		occupied := len(rm.peers)
		if departing != "" {
			occupied--
		}
		if occupied >= capacity {
			return fmt.Sprintf("room full (max %d peers)", rm.maxPeers)
		}
	}

	others := make([]*wsConn, 0, len(rm.peers))
	if rm.topology == TopologyStar {
		if peerID == rm.hostID {
			// Authenticated host rejoined a Star room: notify all waiting guests so they restore channels.
			for id, c := range rm.peers {
				if id != peerID && !gone(id) {
					others = append(others, c)
				}
			}
		} else if hostConn, ok := rm.peers[rm.hostID]; ok && !gone(rm.hostID) {
			others = append(others, hostConn)
		}
	} else {
		for id, c := range rm.peers {
			if id != peerID && !gone(id) {
				others = append(others, c)
			}
		}
	}
	peerIDs := make([]string, 0, len(rm.peers)+1)
	for id := range rm.peers {
		if id != peerID && !gone(id) {
			peerIDs = append(peerIDs, id)
		}
	}
	peerIDs = append(peerIDs, peerID)
	sort.Strings(peerIDs)
	// The acknowledgement is queued first; a socket that can't take it is not admitted or announced.
	if err := s.sendEnvelope(conn, SignalEnvelope{
		Type:     "room_joined",
		Room:     code,
		PeerID:   peerID,
		HostID:   rm.hostID,
		Topology: rm.topology,
		MaxPeers: rm.maxPeers,
		Peers:    peerIDs,
	}); err != nil {
		return "connection closed"
	}
	if leave != nil {
		leave()
	}
	conn.provenID = proven || (conn.provenID && rm.peers[peerID] == conn)
	rm.peers[peerID] = conn
	if peerID == rm.hostID && rm.wantPublic {
		rm.isPublic = true
	}
	rm.lastActive = s.nowFunc()
	rm.emptySince = time.Time{}
	conn.setRoom(code)
	for _, otherConn := range others {
		s.sendEnvelope(otherConn, SignalEnvelope{
			Type:     "peer_joined",
			Room:     code,
			PeerID:   peerID,
			HostID:   rm.hostID,
			Topology: rm.topology,
		})
	}
	return ""
}

const errPeerActive = "peerId already active in room"

// replacePeer makes room for conn to come back as peerID, and reports whether the place is free now. Everyone
// in a room knows the others' peer IDs, so conn has to be proven to own this one, and for a host's place to
// have the host token. The socket that holds the place loses it when nobody is behind it any more, as a phone
// that changes network can't close its old one. A guest's place also goes to its owner when whoever took it
// meanwhile never proved to be them.
func (s *SignalingServer) replacePeer(code, peerID, hostToken string, proven bool, conn *wsConn) bool {
	s.mu.Lock()
	var old *wsConn
	impostor := false
	if rm, exists := s.rooms[code]; exists {
		allowed := proven
		if peerID == rm.hostID {
			allowed = rm.acceptsHostToken(hostToken)
		}
		if allowed {
			old = rm.peers[peerID]
			impostor = old != nil && peerID != rm.hostID && !old.provenID
		}
	}
	s.mu.Unlock()
	if old == nil || old == conn || (!impostor && old.answers(s.aliveWithin, s.probeTimeout)) {
		return false
	}
	// The others see the old socket leave before the new one joins, as after any lost connection.
	s.removePeer(code, peerID, old)
	_ = old.Close()
	return true
}

// provesPeerID reports whether proof is a signature for this room by the owner of peerID, which in the
// game's clients is an Ed25519 public key in hex. It must match RelayPlaceProof in the core module.
func provesPeerID(code, peerID, proof string) bool {
	key, keyErr := hex.DecodeString(peerID)
	sig, sigErr := hex.DecodeString(proof)
	return keyErr == nil && sigErr == nil && len(key) == ed25519.PublicKeySize && len(sig) == ed25519.SignatureSize &&
		ed25519.Verify(ed25519.PublicKey(key), []byte("MCG-PLACE-V1|"+code+"|"+peerID), sig)
}

// transferHost moves the room's host seat from peerID, which must hold it on conn, to target, which must
// be in the room. The new host gets a fresh token, so the old one can no longer reclaim the seat.
// Errors start with "host transfer" so a client can tell them from other relay errors.
func (s *SignalingServer) transferHost(code, peerID, target, hostName string, conn *wsConn) string {
	token, err := generateHostToken()
	if err != nil {
		return "host transfer failed: unable to allocate host token"
	}
	s.mu.Lock()
	defer s.mu.Unlock()
	rm, exists := s.rooms[code]
	if !exists || rm.hostID != peerID || rm.peers[peerID] != conn {
		return "host transfer refused: only the host can transfer the room"
	}
	if _, present := rm.peers[target]; !present || target == peerID {
		return "host transfer refused: that player is not in the room"
	}
	rm.hostID = target
	rm.hostToken = token
	rm.hostName = trimField(hostName, 36)
	rm.lastActive = s.nowFunc()
	peerIDs := make([]string, 0, len(rm.peers))
	for id := range rm.peers {
		peerIDs = append(peerIDs, id)
	}
	sort.Strings(peerIDs)
	for id, c := range rm.peers {
		env := SignalEnvelope{Type: "host_changed", Room: code, HostID: target, Topology: rm.topology, Peers: peerIDs}
		if id == target {
			env.HostToken = token
		}
		s.sendEnvelope(c, env)
	}
	return ""
}

func (s *SignalingServer) relaySignal(code string, env SignalEnvelope) {
	if env.Target != "" && env.Target == env.PeerID {
		return
	}
	data, err := json.Marshal(env)
	if err != nil {
		return
	}
	s.mu.Lock()
	rm, exists := s.rooms[code]
	if !exists {
		s.mu.Unlock()
		return
	}
	// An idle room past its TTL is expired even if the cleanup sweep has not run yet;
	// a relay must not revive it by refreshing its activity.
	now := s.nowFunc()
	if now.Sub(rm.lastActive) > s.roomTTL {
		s.mu.Unlock()
		return
	}
	rm.lastActive = now
	var targets []*wsConn
	if rm.topology == TopologyStar && env.PeerID != rm.hostID {
		// In star topology, non-host peers may ONLY communicate with the host.
		if env.Target == "" || env.Target == rm.hostID {
			if hostConn, ok := rm.peers[rm.hostID]; ok {
				targets = append(targets, hostConn)
			}
		}
	} else if env.Target != "" {
		if dest, ok := rm.peers[env.Target]; ok {
			targets = append(targets, dest)
		}
	} else {
		for id, c := range rm.peers {
			if id != env.PeerID {
				targets = append(targets, c)
			}
		}
	}
	// Queue (never write) while holding s.mu: enqueueing does not block, and doing it here orders each
	// relay against the membership changes of the room. A frame tagged with the room is dropped if its
	// destination has left the room before the frame is written.
	for _, dest := range targets {
		if dest.Enqueue(code, data) == nil {
			s.totalMessagesRelay.Add(1)
		}
	}
	s.mu.Unlock()
}

func (s *SignalingServer) removePeer(code, peerID string, conn *wsConn) {
	s.mu.Lock()
	defer s.mu.Unlock()
	s.removePeerLocked(code, peerID, conn)
}

// removePeerLocked is removePeer for a caller that holds s.mu.
func (s *SignalingServer) removePeerLocked(code, peerID string, conn *wsConn) {
	rm, exists := s.rooms[code]
	if !exists {
		return
	}
	if conn.roomCode() == code {
		conn.setRoom("")
	}
	if rm.peers[peerID] != conn {
		// This player already left on conn, and may be back on another one.
		return
	}
	delete(rm.peers, peerID)
	// GET /rooms stops listing the room while its host is away (see handleRooms).
	hostLeft := peerID == rm.hostID
	remaining := make([]*wsConn, 0, len(rm.peers))
	for _, c := range rm.peers {
		remaining = append(remaining, c)
	}
	if len(rm.peers) == 0 {
		// Keep the room (unlisted, as its host is gone) for a short reconnect window instead of deleting
		// it and its host token; cleanup and capacity eviction remove it once the grace passes.
		rm.emptySince = s.nowFunc()
	}
	// Queue peer_left before releasing s.mu so a later reclaim of the same peer ID (whose peer_joined is
	// queued under s.mu too) can never be announced before this departure.
	for _, c := range remaining {
		s.sendEnvelope(c, SignalEnvelope{
			Type:     "peer_left",
			Room:     code,
			PeerID:   peerID,
			HostLeft: hostLeft,
		})
	}
}

// leaver returns what moving conn out of its current room does (nil when it is in none), to run with s.mu held.
func (s *SignalingServer) leaver(code, peerID string, conn *wsConn) func() {
	if code == "" || peerID == "" {
		return nil
	}
	return func() { s.removePeerLocked(code, peerID, conn) }
}

// sendEnvelope queues env on conn without blocking (see wsConn.Enqueue), so it is safe to call while
// holding s.mu. Stalled or broken peers are disconnected by the queue instead of delaying others.
func (s *SignalingServer) sendEnvelope(conn *wsConn, env SignalEnvelope) error {
	data, err := json.Marshal(env)
	if err != nil {
		return err
	}
	return conn.Enqueue("", data)
}

func generateRoomCode() (string, error) {
	b := make([]byte, 6)
	max := big.NewInt(int64(len(roomCodeChars)))
	for i := range b {
		n, err := rand.Int(rand.Reader, max)
		if err != nil {
			return "", err
		}
		b[i] = roomCodeChars[n.Int64()]
	}
	return string(b), nil
}

func generateHostToken() (string, error) {
	b := make([]byte, 32)
	if _, err := rand.Read(b); err != nil {
		return "", err
	}
	return hex.EncodeToString(b), nil
}
