package tunnel

import (
	"testing"
	"time"

	C "github.com/metacubex/mihomo/constant"
)

type delayProxy struct {
	C.Proxy
	histories map[string]C.ProxyState
}

func (p delayProxy) ExtraDelayHistories() map[string]C.ProxyState { return p.histories }

func TestProxyDelay(t *testing.T) {
	p := delayProxy{histories: make(map[string]C.ProxyState)}
	if got := ProxyDelay(p); got != 0 {
		t.Fatalf("no history = %d", got)
	}
	sample := func(at int64, ms uint16) C.ProxyState {
		return C.ProxyState{Alive: true, History: []C.DelayHistory{{Time: time.Unix(at, 0), Delay: ms}}}
	}
	p.histories["one"] = sample(2, 12)
	p.histories["two"] = sample(3, 34)
	if got := ProxyDelay(p); got != 34 {
		t.Fatalf("latest provider sample = %d", got)
	}
	p.histories[defaultTestURL] = sample(1, 123)
	if got := ProxyDelay(p); got != 123 {
		t.Fatalf("manual test = %d", got)
	}
	p.histories[defaultTestURL] = sample(4, 0xffff)
	if got := ProxyDelay(p); got != -1 {
		t.Fatalf("timeout = %d", got)
	}
}
