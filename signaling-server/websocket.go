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
	"strings"
	"sync"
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
	isClient    bool
	readTimeout time.Duration
}

func upgradeWebSocket(w http.ResponseWriter, r *http.Request) (*wsConn, error) {
	if r.Method != http.MethodGet {
		http.Error(w, "method not allowed", http.StatusMethodNotAllowed)
		return nil, errors.New("websocket upgrade requires GET")
	}
	// Native mobile/JVM clients omit Origin; reject browser cross-site WebSocket connections (CSWSH).
	if strings.TrimSpace(r.Header.Get("Origin")) != "" {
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
	return &wsConn{conn: netConn, br: rw.Reader, bw: rw.Writer, isClient: false}, nil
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
	return &wsConn{conn: conn, br: br, bw: bufio.NewWriter(conn), isClient: true}, nil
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

func (c *wsConn) WriteTextLocked(payload []byte) error {
	return c.writeFrameLocked(opTextFrame, payload)
}

func (c *wsConn) writeFrame(opcode byte, payload []byte) error {
	c.writeMu.Lock()
	defer c.writeMu.Unlock()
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

func (c *wsConn) Close() error {
	return c.conn.Close()
}
