package tunnel

import (
	"sort"
	"strings"

	"github.com/dlclark/regexp2"

	"github.com/metacubex/mihomo/adapter/outboundgroup"
	C "github.com/metacubex/mihomo/constant"
	"github.com/metacubex/mihomo/log"
	"github.com/metacubex/mihomo/tunnel"
)

type SortMode int

const (
	Default SortMode = iota
	Title
	Delay
)

type Proxy struct {
	Name     string `json:"name"`
	Title    string `json:"title"`
	Subtitle string `json:"subtitle"`
	Type     string `json:"type"`
	Delay    int    `json:"delay"`
}

type ProxyGroup struct {
	Name    string   `json:"name,omitempty"`
	Type    string   `json:"type"`
	Now     string   `json:"now"`
	Icon    string   `json:"icon,omitempty"`
	Hidden  bool     `json:"hidden"`
	Proxies []*Proxy `json:"proxies"`
}

type sortableProxyList struct {
	list []*Proxy
	less func(a, b *Proxy) bool
}

func (s *sortableProxyList) Len() int {
	return len(s.list)
}

func (s *sortableProxyList) Less(i, j int) bool {
	return s.less(s.list[i], s.list[j])
}

func (s *sortableProxyList) Swap(i, j int) {
	s.list[i], s.list[j] = s.list[j], s.list[i]
}

func QueryProxyGroupNames(excludeNotSelectable bool) []string {
	globalProxy := tunnel.Proxies()["GLOBAL"]
	if globalProxy == nil {
		return []string{}
	}

	global, ok := globalProxy.Adapter().(outboundgroup.ProxyGroup)
	if !ok {
		return []string{}
	}

	proxies := global.Providers()[0].Proxies()
	result := make([]string, 0, len(proxies)+1)

	if !excludeNotSelectable || globalProxy.Type() == C.Selector {
		result = append(result, "GLOBAL")
	}

	for _, p := range proxies {
		if _, ok := p.Adapter().(outboundgroup.ProxyGroup); ok {
			if !excludeNotSelectable || p.Type() == C.Selector {
				result = append(result, p.Name())
			}
		}
	}

	return result
}

func QueryProxyGroup(name string, sortMode SortMode, uiSubtitlePattern *regexp2.Regexp) *ProxyGroup {
	p := tunnel.Proxies()[name]

	if p == nil {
		log.Warnln("Query group `%s`: not found", name)

		return nil
	}

	g, ok := p.Adapter().(outboundgroup.ProxyGroup)
	if !ok {
		log.Warnln("Query group `%s`: invalid type %s", name, p.Type().String())

		return nil
	}

	proxies := convertProxies(g.Proxies(), uiSubtitlePattern)

	switch sortMode {
	case Title:
		wrapper := &sortableProxyList{
			list: proxies,
			less: func(a, b *Proxy) bool {
				return strings.Compare(a.Title, b.Title) < 0
			},
		}

		sort.Sort(wrapper)
	case Delay:
		wrapper := &sortableProxyList{
			list: proxies,
			less: func(a, b *Proxy) bool {
				return a.Delay < b.Delay
			},
		}

		sort.Sort(wrapper)
	case Default:
	default:
	}

	return &ProxyGroup{
		Name:    name,
		Type:    g.Type().String(),
		Now:     g.Now(),
		Icon:    proxyGroupIcon(g),
		Hidden:  g.Hidden(),
		Proxies: proxies,
	}
}

func proxyGroupIcon(group outboundgroup.ProxyGroup) string {
	switch g := group.(type) {
	case *outboundgroup.Selector:
		return g.Icon()
	case *outboundgroup.URLTest:
		return g.Icon()
	case *outboundgroup.LoadBalance:
		return g.Icon()
	case *outboundgroup.Fallback:
		return g.Icon()
	default:
		return ""
	}
}

func PatchSelector(selector, name string) bool {
	p := tunnel.Proxies()[selector]

	if p == nil {
		log.Warnln("Patch selector `%s`: not found", selector)

		return false
	}

	g, ok := p.Adapter().(outboundgroup.ProxyGroup)
	if !ok {
		log.Warnln("Patch selector `%s`: invalid type %s", selector, p.Type().String())

		return false
	}

	s, ok := g.(outboundgroup.SelectAble)
	if !ok {
		log.Warnln("Patch selector `%s`: invalid type %s", selector, p.Type().String())

		return false
	}

	if err := s.Set(name); err != nil {
		log.Warnln("Patch selector `%s`: %s", selector, err.Error())
		return false
	}

	log.Infoln("Patch selector %s -> %s", selector, name)

	closeConnByGroup(selector)

	return true
}

func convertProxies(proxies []C.Proxy, uiSubtitlePattern *regexp2.Regexp) []*Proxy {
	result := make([]*Proxy, 0, 128)

	for _, p := range proxies {
		name := p.Name()
		title := name
		subtitle := p.Type().String()

		if uiSubtitlePattern != nil {
			if _, ok := p.Adapter().(outboundgroup.ProxyGroup); !ok {
				runes := []rune(name)
				match, err := uiSubtitlePattern.FindRunesMatch(runes)
				if err == nil && match != nil {
					title = string(runes[:match.Index]) + string(runes[match.Index+match.Length:])
					subtitle = string(runes[match.Index : match.Index+match.Length])
				}
			}
		}
		result = append(result, &Proxy{
			Name:     name,
			Title:    strings.TrimSpace(title),
			Subtitle: strings.TrimSpace(subtitle),
			Type:     p.Type().String(),
			Delay:    ProxyDelay(p),
		})
	}
	return result
}

// ProxyDelay prefers the URL used by manual checks. For provider-only tests
// use the latest sample rather than depending on Go's map iteration order.
func ProxyDelay(p C.Proxy) int {
	histories := p.ExtraDelayHistories()
	state := histories[defaultTestURL]
	if len(state.History) == 0 {
		for _, other := range histories {
			if n := len(other.History); n > 0 && (len(state.History) == 0 ||
				other.History[n-1].Time.After(state.History[len(state.History)-1].Time)) {
				state = other
			}
		}
	}
	if len(state.History) == 0 {
		return 0
	}
	delay := state.History[len(state.History)-1].Delay
	if !state.Alive || delay == 0 || delay == 0xffff {
		return -1
	}
	return int(delay)
}
