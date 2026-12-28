package main

/*
#cgo LDFLAGS: -llog
#include <stdlib.h>
#include <stdint.h>

extern int glbox_protect_fd(int fd);
extern void glbox_emit_log(int level, const char *msg);
extern void glbox_android_log(const char *msg);
*/
import "C"

import (
	"context"
	"fmt"
	"net"
	"net/netip"
	"runtime/debug"
	"sync"
	"sync/atomic"
	"time"
	"unsafe"

	box "github.com/sagernet/sing-box"
	"github.com/sagernet/sing-box/adapter"
	"github.com/sagernet/sing-box/common/urltest"
	CBox "github.com/sagernet/sing-box/constant"
	"github.com/sagernet/sing-box/include"
	"github.com/sagernet/sing-box/log"
	"github.com/sagernet/sing-box/option"
	tun "github.com/sagernet/sing-tun"
	"github.com/sagernet/sing/common/buf"
	"github.com/sagernet/sing/common/control"
	E "github.com/sagernet/sing/common/exceptions"
	"github.com/sagernet/sing/common/json"
	"github.com/sagernet/sing/common/logger"
	M "github.com/sagernet/sing/common/metadata"
	N "github.com/sagernet/sing/common/network"
	"github.com/sagernet/sing/common/x/list"
	"github.com/sagernet/sing/service"
)

type activeInstance struct {
	cancel   context.CancelFunc
	instance *box.Box
	tunStack tun.Stack
	tunDev   tun.Tun
}

var (
	stateMu   sync.Mutex
	active    *activeInstance
	rxCounter atomic.Int64
	txCounter atomic.Int64
)

func main() {}

// --- Platform Log Writer ---

type jniLogWriter struct{}

func (w *jniLogWriter) DisableColors() bool { return true }

func (w *jniLogWriter) WriteMessage(level log.Level, message string) {
	cmsg := C.CString(message)
	C.glbox_emit_log(C.int(level), cmsg)
	C.free(unsafe.Pointer(cmsg))
}

// --- No-op DefaultInterfaceMonitor for non-root Android ---

type noopInterfaceMonitor struct {
	mu           sync.Mutex
	myInterfaces []string
}

func (m *noopInterfaceMonitor) Start() error                              { return nil }
func (m *noopInterfaceMonitor) Close() error                              { return nil }
func (m *noopInterfaceMonitor) DefaultInterface() *control.Interface      { return nil }
func (m *noopInterfaceMonitor) OverrideAndroidVPN() bool                  { return false }
func (m *noopInterfaceMonitor) AndroidVPNEnabled() bool                   { return true }
func (m *noopInterfaceMonitor) RegisterCallback(cb tun.DefaultInterfaceUpdateCallback) *list.Element[tun.DefaultInterfaceUpdateCallback] {
	return nil
}
func (m *noopInterfaceMonitor) UnregisterCallback(el *list.Element[tun.DefaultInterfaceUpdateCallback]) {}
func (m *noopInterfaceMonitor) RegisterMyInterface(name string) {
	m.mu.Lock()
	m.myInterfaces = append(m.myInterfaces, name)
	m.mu.Unlock()
}
func (m *noopInterfaceMonitor) MyInterfaces() []string {
	m.mu.Lock()
	defer m.mu.Unlock()
	out := make([]string, len(m.myInterfaces))
	copy(out, m.myInterfaces)
	return out
}

// --- Android PlatformInterface ---

type androidPlatform struct {
	protect bool
}

func (p *androidPlatform) Initialize(networkManager adapter.NetworkManager) error { return nil }
func (p *androidPlatform) UsePlatformAutoDetectInterfaceControl() bool            { return p.protect }
func (p *androidPlatform) AutoDetectInterfaceControl(fd int) error {
	if !p.protect {
		return nil
	}
	if C.glbox_protect_fd(C.int(fd)) == 0 {
		return E.New("VpnService.protect failed for fd ", fd)
	}
	return nil
}
func (p *androidPlatform) UsePlatformInterface() bool { return false }
func (p *androidPlatform) OpenInterface(options *tun.Options, platformOptions option.TunPlatformOptions) (tun.Tun, error) {
	return nil, E.New("unsupported")
}
func (p *androidPlatform) ProcessPlatformOptions(options option.TunPlatformOptions) error { return nil }
func (p *androidPlatform) UsePlatformDefaultInterfaceMonitor() bool                       { return true }
func (p *androidPlatform) CreateDefaultInterfaceMonitor(l logger.Logger) tun.DefaultInterfaceMonitor {
	return &noopInterfaceMonitor{}
}
func (p *androidPlatform) UsePlatformNetworkInterfaces() bool { return false }
func (p *androidPlatform) NetworkInterfaces() ([]adapter.NetworkInterface, error) {
	return nil, nil
}
func (p *androidPlatform) UnderNetworkExtension() bool                { return false }
func (p *androidPlatform) NetworkExtensionIncludeAllNetworks() bool   { return false }
func (p *androidPlatform) ClearDNSCache()                             {}
func (p *androidPlatform) RequestPermissionForWIFIState() error       { return nil }
func (p *androidPlatform) ReadWIFIState(ctx context.Context) adapter.WIFIState {
	return adapter.WIFIState{}
}
func (p *androidPlatform) UsePlatformConnectionOwnerFinder() bool { return false }
func (p *androidPlatform) FindConnectionOwner(req *adapter.FindConnectionOwnerRequest) (*adapter.ConnectionOwner, error) {
	return nil, E.New("unsupported")
}
func (p *androidPlatform) UsePlatformWIFIMonitor() bool { return false }
func (p *androidPlatform) UsePlatformNotification() bool { return false }
func (p *androidPlatform) SendNotification(n *adapter.Notification) error { return nil }
func (p *androidPlatform) CancelNotification(id string, typeID int32) error { return nil }
func (p *androidPlatform) MyInterfaceAddress() []netip.Addr { return nil }
func (p *androidPlatform) UsePlatformNeighborResolver() bool { return false }
func (p *androidPlatform) StartNeighborMonitor(l adapter.NeighborUpdateListener) error { return nil }
func (p *androidPlatform) CloseNeighborMonitor(l adapter.NeighborUpdateListener) error { return nil }
func (p *androidPlatform) UsePlatformShell() bool { return false }
func (p *androidPlatform) CheckPlatformShell() error { return E.New("unsupported") }
func (p *androidPlatform) OpenShellSession(user *adapter.PlatformUser, cmd string, env []string, term string, rows, cols int32) (adapter.ShellSession, error) {
	return nil, E.New("unsupported")
}
func (p *androidPlatform) LookupUser(username string) (*adapter.PlatformUser, error) {
	return nil, E.New("unsupported")
}
func (p *androidPlatform) LookupSFTPServer() (string, error) { return "", E.New("unsupported") }
func (p *androidPlatform) ReadSystemSSHHostKey() ([]byte, error) { return nil, E.New("unsupported") }
func (p *androidPlatform) TailscaleHostname() string { return "" }
func (p *androidPlatform) UsePlatformBridge() bool { return false }
func (p *androidPlatform) CreateBridge(options adapter.BridgeOptions) (adapter.BridgeSession, error) {
	return nil, E.New("unsupported")
}

// --- Traffic Stats Tracker ---

type statsTracker struct{}

type countingConn struct {
	net.Conn
}

func (c *countingConn) Read(b []byte) (int, error) {
	n, err := c.Conn.Read(b)
	if n > 0 {
		txCounter.Add(int64(n))
	}
	return n, err
}

func (c *countingConn) Write(b []byte) (int, error) {
	n, err := c.Conn.Write(b)
	if n > 0 {
		rxCounter.Add(int64(n))
	}
	return n, err
}

type countingPacketConn struct {
	N.PacketConn
}

func (c *countingPacketConn) ReadPacket(buffer *buf.Buffer) (M.Socksaddr, error) {
	dest, err := c.PacketConn.ReadPacket(buffer)
	if err == nil {
		txCounter.Add(int64(buffer.Len()))
	}
	return dest, err
}

func (c *countingPacketConn) WritePacket(buffer *buf.Buffer, destination M.Socksaddr) error {
	n := buffer.Len()
	err := c.PacketConn.WritePacket(buffer, destination)
	if err == nil && n > 0 {
		rxCounter.Add(int64(n))
	}
	return err
}

func (t *statsTracker) RoutedConnection(ctx context.Context, conn net.Conn, metadata adapter.InboundContext, matchedRule adapter.Rule, matchOutbound adapter.Outbound) net.Conn {
	return &countingConn{Conn: conn}
}

func (t *statsTracker) RoutedPacketConnection(ctx context.Context, conn N.PacketConn, metadata adapter.InboundContext, matchedRule adapter.Rule, matchOutbound adapter.Outbound) N.PacketConn {
	return &countingPacketConn{PacketConn: conn}
}

func (t *statsTracker) RoutedFlow(ctx context.Context, metadata adapter.InboundContext, matchedRule adapter.Rule, matchOutbound adapter.Outbound) tun.FlowTracker {
	return nil
}

// --- TUN Handler routing directly into sing-box Router ---

type tunRouterHandler struct {
	ctx    context.Context
	router adapter.Router
}

func (h *tunRouterHandler) JudgeFlow(network uint8, source netip.AddrPort, destination netip.AddrPort, firstPacket []byte) tun.FlowVerdict {
	return tun.FlowVerdict{Action: tun.ActionAccept}
}

func (h *tunRouterHandler) NewDNSPacket(payload []byte, source M.Socksaddr, destination M.Socksaddr, writer N.PacketWriter) {
	metadata := adapter.InboundContext{
		Inbound:     "tun-in",
		InboundType: "tun",
		Network:     N.NetworkUDP,
		Source:      source,
		Destination: destination,
	}
	h.router.HijackDNSPacket(h.ctx, payload, writer, metadata)
}

func (h *tunRouterHandler) NewConnectionEx(ctx context.Context, conn net.Conn, source M.Socksaddr, destination M.Socksaddr, onClose N.CloseHandlerFunc) {
	metadata := adapter.InboundContext{
		Inbound:     "tun-in",
		InboundType: "tun",
		Network:     N.NetworkTCP,
		Source:      source,
		Destination: destination,
	}
	h.router.RouteConnectionEx(ctx, conn, metadata, onClose)
}

func (h *tunRouterHandler) NewPacketConnectionEx(ctx context.Context, conn N.PacketConn, source M.Socksaddr, destination M.Socksaddr, onClose N.CloseHandlerFunc) {
	metadata := adapter.InboundContext{
		Inbound:     "tun-in",
		InboundType: "tun",
		Network:     N.NetworkUDP,
		Source:      source,
		Destination: destination,
	}
	h.router.RoutePacketConnectionEx(ctx, conn, metadata, onClose)
}

// --- Exported C Functions ---

func stopLocked() {
	if active == nil {
		return
	}
	inst := active
	active = nil
	inst.cancel()
	if inst.tunStack != nil {
		_ = inst.tunStack.Close()
	}
	if inst.tunDev != nil {
		_ = inst.tunDev.Close()
	}
	if inst.instance != nil {
		_ = inst.instance.Close()
	}
}

//export glboxStart
func glboxStart(configJson *C.char, tunFd C.int, mtu C.int, tunAddrV4 *C.char) *C.char {
	stateMu.Lock()
	defer stateMu.Unlock()

	stopLocked()
	rxCounter.Store(0)
	txCounter.Store(0)

	// Keep Go heap compact on Android.
	debug.SetMemoryLimit(64 * 1024 * 1024)

	cfgBytes := []byte(C.GoString(configJson))
	addrStr := C.GoString(tunAddrV4)
	prefixV4, err := netip.ParsePrefix(addrStr)
	if err != nil {
		androidLogf("start invalid tun addr %q: %v", addrStr, err)
		return C.CString(fmt.Sprintf("invalid tun address %q: %v", addrStr, err))
	}

	rootCtx, cancel := context.WithCancel(context.Background())
	ctx := include.Context(rootCtx)
	ctx = service.ContextWith[adapter.PlatformInterface](ctx, &androidPlatform{protect: true})

	options, err := json.UnmarshalExtendedContext[option.Options](ctx, cfgBytes)
	if err != nil {
		cancel()
		androidLogf("start decode config: %v", err)
		return C.CString(fmt.Sprintf("decode config: %v", err))
	}

	instance, err := box.New(box.Options{
		Context:           ctx,
		Options:           options,
		PlatformLogWriter: &jniLogWriter{},
	})
	if err != nil {
		cancel()
		androidLogf("start create sing-box: %v", err)
		return C.CString(fmt.Sprintf("create sing-box: %v", err))
	}

	instance.Router().AppendTracker(&statsTracker{})

	if err := instance.Start(); err != nil {
		_ = instance.Close()
		cancel()
		androidLogf("start sing-box: %v", err)
		return C.CString(fmt.Sprintf("start sing-box: %v", err))
	}

	tunOpts := tun.Options{
		FileDescriptor: int(tunFd),
		MTU:            uint32(mtu),
		Inet4Address:   []netip.Prefix{prefixV4},
		Logger:         logger.NOP(),
	}
	tunDev, err := tun.New(tunOpts)
	if err != nil {
		_ = instance.Close()
		cancel()
		androidLogf("start open tun fd: %v", err)
		return C.CString(fmt.Sprintf("open tun fd: %v", err))
	}

	handler := &tunRouterHandler{
		ctx:    ctx,
		router: instance.Router(),
	}
	tunStack, err := tun.NewStack("gvisor", tun.StackOptions{
		Context:    ctx,
		Tun:        tunDev,
		TunOptions: tunOpts,
		UDPTimeout: 5 * time.Minute,
		Handler:    handler,
		Logger:     logger.NOP(),
	})
	if err != nil {
		_ = tunDev.Close()
		_ = instance.Close()
		cancel()
		androidLogf("start create gvisor stack: %v", err)
		return C.CString(fmt.Sprintf("create gvisor tun stack: %v", err))
	}

	if err := tunStack.Start(); err != nil {
		_ = tunStack.Close()
		_ = tunDev.Close()
		_ = instance.Close()
		cancel()
		androidLogf("start tun stack: %v", err)
		return C.CString(fmt.Sprintf("start tun stack: %v", err))
	}

	androidLogf("glboxStart OK (mtu=%d, tun=%s)", int(mtu), addrStr)

	active = &activeInstance{
		cancel:   cancel,
		instance: instance,
		tunStack: tunStack,
		tunDev:   tunDev,
	}
	return nil
}

//export glboxStop
func glboxStop() {
	stateMu.Lock()
	defer stateMu.Unlock()
	stopLocked()
}

//export glboxGetStats
func glboxGetStats(rxOut *C.int64_t, txOut *C.int64_t) {
	if rxOut != nil {
		*rxOut = C.int64_t(rxCounter.Load())
	}
	if txOut != nil {
		*txOut = C.int64_t(txCounter.Load())
	}
}

func androidLogf(format string, args ...any) {
	cmsg := C.CString(fmt.Sprintf(format, args...))
	C.glbox_android_log(cmsg)
	C.free(unsafe.Pointer(cmsg))
}

//export glboxUrlTest
func glboxUrlTest(configJson *C.char, outboundTag *C.char, testUrl *C.char, timeoutMs C.int) C.int {
	cfgBytes := []byte(C.GoString(configJson))
	tag := C.GoString(outboundTag)
	link := C.GoString(testUrl)
	timeout := time.Duration(timeoutMs) * time.Millisecond
	if timeout <= 0 {
		timeout = 4 * time.Second
	}

	rootCtx, cancel := context.WithTimeout(context.Background(), timeout)
	defer cancel()

	ctx := include.Context(rootCtx)
	ctx = service.ContextWith[adapter.PlatformInterface](ctx, &androidPlatform{protect: false})

	options, err := json.UnmarshalExtendedContext[option.Options](ctx, cfgBytes)
	if err != nil {
		androidLogf("urlTest decode config: %v", err)
		return -1
	}

	instance, err := box.New(box.Options{
		Context: ctx,
		Options: options,
	})
	if err != nil {
		androidLogf("urlTest box.New: %v", err)
		return -1
	}
	defer instance.Close()

	if err := instance.Start(); err != nil {
		androidLogf("urlTest box.Start: %v", err)
		return -1
	}

	out, loaded := instance.Outbound().Outbound(tag)
	if !loaded {
		androidLogf("urlTest outbound not found: %s", tag)
		return -1
	}

	delay, err := urltest.URLTest(rootCtx, link, out)
	if err != nil {
		androidLogf("urlTest %s: %v", tag, err)
		return -1
	}
	return C.int(delay)
}

//export glboxVersion
func glboxVersion() *C.char {
	return C.CString("sing-box-forkop " + CBox.Version)
}
