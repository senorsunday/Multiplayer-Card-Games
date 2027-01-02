package main

import (
	"bufio"
	"crypto/rand"
	"crypto/sha1"
	"encoding/base64"
	"encoding/binary"
	"errors"
	"fmt"
	"io"
	"net"
	"net/http"
	"os"
	"strings"
	"sync"
	"sync/atomic"
	"time"
)

// Minimal RFC 6455 WebSocket implementation using Go standard library only
// so the signaling server builds with zero third-party module dependencies.

const (
	wsMagicGUID             = "258EAFA5-E914-47DA-95CA-C5AB0DC85B11"
	opContinuationFrame     = 0x0
	opTextFrame             = 0x1
	opCloseFrame            = 0x8
	opPingFrame             = 0x9
	opPongFrame             = 0xA
	defaultWriteTimeout     = 5 * time.Second
	maxControlFramePayload  = 125
	maxControlFramesPerRead = 16
	controlFrameWindow      = 10 * time.Second
)

var (
	ErrPayloadTooLarge      = errors.New("websocket payload exceeds max size")
	ErrClosed               = errors.New("websocket connection closed")
	ErrUnmaskedFrame        = errors.New("client websocket frame must be masked (RFC 6455)")
	ErrProtocol             = errors.New("websocket protocol violation")
	ErrTooManyControlFrames = errors.New("too many consecutive websocket control frames")
)

type wsConn struct {
	conn        net.Conn
	br          *bufio.Reader
	bw          *bufio.Writer
	writeMu     sync.Mutex
	closeSent   bool // guarded by writeMu: a Close frame went out, so nothing may follow it
	isClient    bool
	readTimeout time.Duration
	heardAt     atomic.Int64 // when this side last read a frame, in Unix nanoseconds
	probeMu     sync.Mutex
	probing     *probe // the Ping under way, guarded by probeMu (see answers)
	provenID    bool   // its player signed for the peer ID it holds; guarded by SignalingServer.mu
	// onPong, when set (tests only, before reading starts), sees each Pong frame this side reads.
	onPong func(payload []byte)

	// Server-side outbound queue (nil for client connections). Every server-originated text frame goes
	// through it so one stalled socket never delays deliveries to other sockets, and frames reach the
	// peer in the order they were queued.
	outQ        chan outFrame
	outBytes    atomic.Int64
	stopWriter  chan struct{}
	writerDone  chan struct{}
	closed      chan struct{}
	closeOnce   sync.Once
	stopOnce    sync.Once
	currentRoom atomic.Value // string: room this socket is registered in ("" when none)
}

type outFrame struct {
	room string // non-empty: drop the frame if the socket has left this room before it is written
	data []byte
}

const (
	maxOutboundFrames = 256
	maxOutboundBytes  = 2 * 1024 * 1024
)

func upgradeWebSocket(w http.ResponseWriter, r *http.Request) (*wsConn, error) {
	if r.Method != http.MethodGet {
		http.Error(w, "method not allowed", http.StatusMethodNotAllowed)
		return nil, errors.New("websocket upgrade requires GET")
	}
	// Native mobile/JVM clients omit Origin. Browsers always send one: only the game's own web
	// build may connect, which blocks cross-site WebSocket hijacking (CSWSH) from any other page.
	if origin := strings.TrimSpace(r.Header.Get("Origin")); origin != "" && !isAllowedOrigin(origin) {
		http.Error(w, "forbidden origin", http.StatusForbidden)
		return nil, errors.New("cross-site websocket origin forbidden")
	}
	if !strings.EqualFold(r.Header.Get("Upgrade"), "websocket") {
		http.Error(w, "expected Upgrade: websocket", http.StatusBadRequest)
		return nil, errors.New("missing websocket upgrade header")
	}
	key := strings.TrimSpace(r.Header.Get("Sec-WebSocket-Key"))
	if len(key) < 16 || len(key) > 64 {
		http.Error(w, "invalid Sec-WebSocket-Key", http.StatusBadRequest)
		return nil, errors.New("invalid Sec-WebSocket-Key")
	}
	if ver := strings.TrimSpace(r.Header.Get("Sec-WebSocket-Version")); ver != "" && ver != "13" {
		http.Error(w, "unsupported Sec-WebSocket-Version", http.StatusUpgradeRequired)
		return nil, errors.New("unsupported Sec-WebSocket-Version")
	}
	hj, ok := w.(http.Hijacker)
	if !ok {
		http.Error(w, "hijacking unsupported", http.StatusInternalServerError)
		return nil, errors.New("response writer does not support hijacking")
	}
	netConn, rw, err := hj.Hijack()
	if err != nil {
		return nil, err
	}
	// Clear any HTTP server ReadTimeout carried over from the upgrade request;
	// handleWS sets explicit WebSocket read deadlines via SetReadTimeout.
	_ = netConn.SetReadDeadline(time.Time{})

	accept := computeAcceptKey(key)
	resp := fmt.Sprintf(
		"HTTP/1.1 101 Switching Protocols\r\nUpgrade: websocket\r\nConnection: Upgrade\r\nSec-WebSocket-Accept: %s\r\n\r\n",
		accept,
	)
	_ = netConn.SetWriteDeadline(time.Now().Add(defaultWriteTimeout))
	if _, err := rw.WriteString(resp); err != nil {
		_ = netConn.Close()
		return nil, err
	}
	if err := rw.Flush(); err != nil {
		_ = netConn.Close()
		return nil, err
	}
	c := &wsConn{conn: netConn, br: rw.Reader, bw: rw.Writer, isClient: false}
	c.startWriter()
	return c, nil
}

func dialWebSocket(addr, path string) (*wsConn, error) {
	conn, err := net.DialTimeout("tcp", addr, 10*time.Second)
	if err != nil {
		return nil, err
	}
	keyBytes := make([]byte, 16)
	_, _ = rand.Read(keyBytes)
	key := base64.StdEncoding.EncodeToString(keyBytes)
	req := fmt.Sprintf(
		"GET %s HTTP/1.1\r\nHost: %s\r\nUpgrade: websocket\r\nConnection: Upgrade\r\nSec-WebSocket-Key: %s\r\nSec-WebSocket-Version: 13\r\n\r\n",
		path, addr, key,
	)
	// Bound the handshake: a server that accepts TCP but never answers must not hang a test.
	_ = conn.SetDeadline(time.Now().Add(10 * time.Second))
	if _, err := io.WriteString(conn, req); err != nil {
		_ = conn.Close()
		return nil, err
	}
	br := bufio.NewReader(conn)
	statusLine, err := br.ReadString('\n')
	if err != nil || !strings.Contains(statusLine, "101") {
		_ = conn.Close()
		return nil, fmt.Errorf("websocket handshake failed: %q (%v)", statusLine, err)
	}
	for {
		line, err := br.ReadString('\n')
		if err != nil {
			_ = conn.Close()
			return nil, err
		}
		if line == "\r\n" || line == "\n" {
			break
		}
	}
	_ = conn.SetDeadline(time.Time{})
	// Test sockets wait at most 10s for a frame unless a test sets its own timeout.
	return &wsConn{conn: conn, br: br, bw: bufio.NewWriter(conn), isClient: true, closed: make(chan struct{}), readTimeout: 10 * time.Second}, nil
}

func computeAcceptKey(key string) string {
	h := sha1.Sum([]byte(key + wsMagicGUID))
	return base64.StdEncoding.EncodeToString(h[:])
}

func (c *wsConn) SetReadTimeout(d time.Duration) {
	c.readTimeout = d
}

func (c *wsConn) ReadText(maxBytes int64) ([]byte, error) {
	controlCount := 0
	controlWindowStart := time.Now()
	inFragment := false
	var fragBuf []byte

	if c.readTimeout > 0 {
		// Enforce a single overall deadline across control frames so Ping/Pong traffic
		// cannot repeatedly extend preJoinTimeout or readTimeout.
		_ = c.conn.SetReadDeadline(time.Now().Add(c.readTimeout))
	}
	for {
		header := make([]byte, 2)
		if _, err := io.ReadFull(c.br, header); err != nil {
			return nil, err
		}
		c.heardAt.Store(time.Now().UnixNano())
		fin := (header[0] & 0x80) != 0
		rsv := header[0] & 0x70
		opcode := header[0] & 0x0F
		masked := (header[1] & 0x80) != 0
		if !c.isClient && !masked {
			return nil, ErrUnmaskedFrame
		}
		if rsv != 0 {
			return nil, ErrProtocol
		}
		length := int64(header[1] & 0x7F)
		isControl := (opcode & 0x08) != 0
		if isControl && (!fin || length > maxControlFramePayload) {
			return nil, ErrProtocol
		}

		switch length {
		case 126:
			ext := make([]byte, 2)
			if _, err := io.ReadFull(c.br, ext); err != nil {
				return nil, err
			}
			length = int64(binary.BigEndian.Uint16(ext))
		case 127:
			ext := make([]byte, 8)
			if _, err := io.ReadFull(c.br, ext); err != nil {
				return nil, err
			}
			length = int64(binary.BigEndian.Uint64(ext))
		}

		if length < 0 || length > maxBytes {
			return nil, ErrPayloadTooLarge
		}

		var maskKey [4]byte
		if masked {
			if _, err := io.ReadFull(c.br, maskKey[:]); err != nil {
				return nil, err
			}
		}

		payload := make([]byte, length)
		if _, err := io.ReadFull(c.br, payload); err != nil {
			return nil, err
		}
		if masked {
			for i := range payload {
				payload[i] ^= maskKey[i%4]
			}
		}

		switch opcode {
		case opTextFrame:
			if inFragment {
				return nil, ErrProtocol
			}
			if fin {
				return payload, nil
			}
			inFragment = true
			fragBuf = append(fragBuf[:0], payload...)
		case opContinuationFrame:
			if !inFragment {
				return nil, ErrProtocol
			}
			if int64(len(fragBuf))+int64(len(payload)) > maxBytes {
				return nil, ErrPayloadTooLarge
			}
			fragBuf = append(fragBuf, payload...)
			if fin {
				return fragBuf, nil
			}
		case opPingFrame:
			if time.Since(controlWindowStart) >= controlFrameWindow {
				controlCount = 0
				controlWindowStart = time.Now()
			}
			controlCount++
			if controlCount > maxControlFramesPerRead {
				return nil, ErrTooManyControlFrames
			}
			_ = c.writeFrame(opPongFrame, payload)
		case opPongFrame:
			if time.Since(controlWindowStart) >= controlFrameWindow {
				controlCount = 0
				controlWindowStart = time.Now()
			}
			controlCount++
			if controlCount > maxControlFramesPerRead {
				return nil, ErrTooManyControlFrames
			}
			if c.onPong != nil {
				c.onPong(payload)
			}
			continue
		case opCloseFrame:
			_ = c.writeFrame(opCloseFrame, nil)
			return nil, ErrClosed
		default:
			return nil, ErrProtocol
		}
	}
}

func (c *wsConn) WriteText(payload []byte) error {
	return c.writeFrame(opTextFrame, payload)
}

func (c *wsConn) writeFrame(opcode byte, payload []byte) error {
	c.writeMu.Lock()
	defer c.writeMu.Unlock()
	// Close is the last frame on a WebSocket: queued text after it is dropped.
	if c.closeSent {
		return ErrClosed
	}
	if opcode == opCloseFrame {
		c.closeSent = true
	}
	return c.writeFrameLocked(opcode, payload)
}

func (c *wsConn) writeFrameLocked(opcode byte, payload []byte) error {
	_ = c.conn.SetWriteDeadline(time.Now().Add(defaultWriteTimeout))

	finAndOp := byte(0x80) | (opcode & 0x0F)
	if err := c.bw.WriteByte(finAndOp); err != nil {
		return err
	}

	maskBit := byte(0)
	if c.isClient {
		maskBit = 0x80
	}
	n := len(payload)
	switch {
	case n < 126:
		if err := c.bw.WriteByte(maskBit | byte(n)); err != nil {
			return err
		}
	case n <= 65535:
		if err := c.bw.WriteByte(maskBit | 126); err != nil {
			return err
		}
		var ext [2]byte
		binary.BigEndian.PutUint16(ext[:], uint16(n))
		if _, err := c.bw.Write(ext[:]); err != nil {
			return err
		}
	default:
		if err := c.bw.WriteByte(maskBit | 127); err != nil {
			return err
		}
		var ext [8]byte
		binary.BigEndian.PutUint64(ext[:], uint64(n))
		if _, err := c.bw.Write(ext[:]); err != nil {
			return err
		}
	}

	if c.isClient {
		var maskKey [4]byte
		_, _ = rand.Read(maskKey[:])
		if _, err := c.bw.Write(maskKey[:]); err != nil {
			return err
		}
		masked := make([]byte, n)
		for i := range payload {
			masked[i] = payload[i] ^ maskKey[i%4]
		}
		if _, err := c.bw.Write(masked); err != nil {
			return err
		}
	} else if n > 0 {
		if _, err := c.bw.Write(payload); err != nil {
			return err
		}
	}
	return c.bw.Flush()
}

func (c *wsConn) startWriter() {
	c.outQ = make(chan outFrame, maxOutboundFrames)
	c.stopWriter = make(chan struct{})
	c.writerDone = make(chan struct{})
	c.closed = make(chan struct{})
	c.currentRoom.Store("")
	go c.writeLoop()
}

func (c *wsConn) setRoom(code string) {
	c.currentRoom.Store(code)
}

func (c *wsConn) roomCode() string {
	code, _ := c.currentRoom.Load().(string)
	return code
}

// Enqueue queues a text frame without blocking. A peer that stops reading until its queue fills is
// disconnected instead of being allowed to delay or silently lose later traffic. Connections without an
// outbound queue (test clients) write synchronously.
func (c *wsConn) Enqueue(room string, payload []byte) error {
	if c.outQ == nil {
		return c.WriteText(payload)
	}
	select {
	case <-c.closed:
		return ErrClosed
	default:
	}
	if c.outBytes.Add(int64(len(payload))) > maxOutboundBytes {
		c.outBytes.Add(-int64(len(payload)))
		_ = c.Close()
		return ErrClosed
	}
	select {
	case c.outQ <- outFrame{room: room, data: payload}:
		return nil
	default:
		c.outBytes.Add(-int64(len(payload)))
		_ = c.Close()
		return ErrClosed
	}
}

func (c *wsConn) writeLoop() {
	defer close(c.writerDone)
	write := func(f outFrame) bool {
		c.outBytes.Add(-int64(len(f.data)))
		if f.room != "" && f.room != c.roomCode() {
			return true
		}
		if err := c.WriteText(f.data); err != nil {
			_ = c.Close()
			return false
		}
		return true
	}
	for {
		select {
		case <-c.closed:
			return
		case f := <-c.outQ:
			if !write(f) {
				return
			}
		case <-c.stopWriter:
			// Flush what is already queued (each write is bounded by its deadline), then stop.
			for {
				select {
				case <-c.closed:
					return
				case f := <-c.outQ:
					if !write(f) {
						return
					}
				default:
					return
				}
			}
		}
	}
}

// FlushAndClose delivers frames already queued for the peer, then closes the socket.
func (c *wsConn) FlushAndClose() error {
	if c.outQ != nil {
		c.stopOnce.Do(func() { close(c.stopWriter) })
		<-c.writerDone
	}
	return c.Close()
}

// probe is one Ping sent to find out whether the other end is still there. alive is set before done closes.
type probe struct {
	done  chan struct{}
	alive bool
}

// answers reports whether the other end is still there: it was heard from within recent, or it answers a
// Ping before wait is over. A phone that changes network leaves its old socket open with nobody behind it.
// Everyone who asks meanwhile shares one Ping, as too many would get a live client dropped for its Pongs.
func (c *wsConn) answers(recent, wait time.Duration) bool {
	c.probeMu.Lock()
	if p := c.probing; p != nil {
		c.probeMu.Unlock()
		<-p.done
		return p.alive
	}
	heard := c.heardAt.Load()
	if time.Since(time.Unix(0, heard)) < recent {
		c.probeMu.Unlock()
		return true
	}
	p := &probe{done: make(chan struct{})}
	c.probing = p
	c.probeMu.Unlock()

	// Not on this goroutine: writing to a dead socket can block until its deadline.
	go func() { _ = c.writeFrame(opPingFrame, nil) }()
	p.alive = c.hearsMore(heard, wait)

	c.probeMu.Lock()
	c.probing = nil
	c.probeMu.Unlock()
	close(p.done)
	return p.alive
}

// hearsMore reports whether a frame newer than heard arrives before wait is over.
func (c *wsConn) hearsMore(heard int64, wait time.Duration) bool {
	deadline := time.NewTimer(wait)
	defer deadline.Stop()
	poll := time.NewTicker(20 * time.Millisecond)
	defer poll.Stop()
	for {
		select {
		case <-c.closed:
			return false
		case <-deadline.C:
			return c.heardAt.Load() != heard
		case <-poll.C:
			if c.heardAt.Load() != heard {
				return true
			}
		}
	}
}

func (c *wsConn) Close() error {
	if c.closed != nil {
		c.closeOnce.Do(func() { close(c.closed) })
	}
	return c.conn.Close()
}

// defaultAllowedOrigins is the published web build. ALLOWED_ORIGINS (comma-separated, exact
// scheme://host[:port] values) replaces it, e.g. to add a staging site or a local dev server.
const defaultAllowedOrigins = "https://senorsunday.github.io"

var allowedOrigins = parseAllowedOrigins(os.Getenv("ALLOWED_ORIGINS"))

func parseAllowedOrigins(raw string) map[string]bool {
	if strings.TrimSpace(raw) == "" {
		raw = defaultAllowedOrigins
	}
	out := map[string]bool{}
	for _, o := range strings.Split(raw, ",") {
		o = strings.TrimRight(strings.ToLower(strings.TrimSpace(o)), "/")
		if o != "" && o != "*" && o != "null" {
			out[o] = true
		}
	}
	return out
}

func isAllowedOrigin(origin string) bool {
	return allowedOrigins[strings.TrimRight(strings.ToLower(origin), "/")]
}
