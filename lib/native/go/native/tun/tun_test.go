package tun

import (
	"syscall"
	"testing"
)

func TestInvalidTunParametersCloseDetachedFD(t *testing.T) {
	for _, tc := range []struct{ gateway, dns string }{
		{"invalid", "172.19.0.2"},
		{"172.19.0.1/30", "invalid"},
	} {
		var descriptors [2]int
		if err := syscall.Pipe(descriptors[:]); err != nil {
			t.Fatal(err)
		}
		closer, err := Start(descriptors[0], "system", tc.gateway, "", tc.dns)
		if err == nil {
			closer.Close()
			t.Fatal("invalid TUN options succeeded")
		}
		if err := syscall.Close(descriptors[0]); err != syscall.EBADF {
			t.Errorf("detached fd not closed: %v", err)
		}
		syscall.Close(descriptors[1])
	}
}
