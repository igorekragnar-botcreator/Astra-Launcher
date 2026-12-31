package download

import (
	"bytes"
	"context"
	"fmt"
	"net/http"
	"net/http/httptest"
	"os"
	"path/filepath"
	"strconv"
	"strings"
	"sync"
	"testing"
	"time"
)

type rangeServer struct {
	mu       sync.Mutex
	data     []byte
	requests []string
	support  bool
}

func (s *rangeServer) handler(w http.ResponseWriter, r *http.Request) {
	s.mu.Lock()
	s.requests = append(s.requests, r.Method+" "+r.Header.Get("Range"))
	s.mu.Unlock()
	if s.support {
		w.Header().Set("Accept-Ranges", "bytes")
		w.Header().Set("ETag", `"astra-test"`)
	}
	total := int64(len(s.data))
	if r.Method == http.MethodHead {
		w.Header().Set("Content-Length", strconv.FormatInt(total, 10))
		w.WriteHeader(http.StatusOK)
		return
	}
	rng := r.Header.Get("Range")
	if s.support && strings.HasPrefix(rng, "bytes=") {
		spec := strings.TrimPrefix(rng, "bytes=")
		parts := strings.SplitN(spec, "-", 2)
		start, err := strconv.ParseInt(parts[0], 10, 64)
		if err != nil || start < 0 || start >= total {
			w.WriteHeader(http.StatusRequestedRangeNotSatisfiable)
			return
		}
		end := total - 1
		if len(parts) == 2 && parts[1] != "" {
			if v, err := strconv.ParseInt(parts[1], 10, 64); err == nil && v < end {
				end = v
			}
		}
		w.Header().Set("Content-Range", fmt.Sprintf("bytes %d-%d/%d", start, end, total))
		w.Header().Set("Content-Length", strconv.FormatInt(end-start+1, 10))
		w.WriteHeader(http.StatusPartialContent)
		_, _ = w.Write(s.data[start : end+1])
		return
	}
	w.Header().Set("Content-Length", strconv.FormatInt(total, 10))
	w.WriteHeader(http.StatusOK)
	_, _ = w.Write(s.data)
}

func (s *rangeServer) snapshot() []string {
	s.mu.Lock()
	defer s.mu.Unlock()
	out := make([]string, len(s.requests))
	copy(out, s.requests)
	return out
}

func makePayload(n int) []byte {
	b := make([]byte, n)
	for i := range b {
		b[i] = byte((i*31 + i/97) & 0xff)
	}
	return b
}

func TestChunkedLargeFileAndResume(t *testing.T) {
	payload := makePayload(5 << 20)
	rs := &rangeServer{data: payload, support: true}
	srv := httptest.NewServer(http.HandlerFunc(rs.handler))
	defer srv.Close()

	dir := t.TempDir()
	task := Task{
		Path: "versions/1.21/1.21.jar",
		URLs: []string{srv.URL + "/client.jar"},
		SHA1: sha1Hex(payload),
		Size: int64(len(payload)),
	}
	target := filepath.Join(dir, filepath.FromSlash(task.Path))
	if err := os.MkdirAll(filepath.Dir(target), 0o755); err != nil {
		t.Fatal(err)
	}

	// Pre-seed a full-size sparse .part with chunk 0 already downloaded so the
	// chunked resume path (not single-stream append) must complete the file.
	cs := chunkSizeFor(int64(len(payload)))
	sparse := make([]byte, len(payload))
	copy(sparse, payload[:cs])
	if err := os.WriteFile(target+".part", sparse, 0o644); err != nil {
		t.Fatal(err)
	}
	initial := &chunkState{
		URL:          srv.URL + "/client.jar",
		Size:         int64(len(payload)),
		ChunkSize:    cs,
		ETag:         `"astra-test"`,
		Chunks:       buildChunks(int64(len(payload)), cs),
	}
	initial.Chunks[0].Done = true
	if err := saveChunkState(statePath(target), initial); err != nil {
		t.Fatal(err)
	}

	res, err := Run(context.Background(), dir, []Task{task}, Options{Workers: 4, Adaptive: true})
	if err != nil {
		t.Fatal(err)
	}
	if res.Downloaded != 1 || res.Failed != 0 {
		t.Fatalf("result = %+v", res)
	}
	got, err := os.ReadFile(target)
	if err != nil || !bytes.Equal(got, payload) {
		t.Fatalf("content mismatch (err=%v, len=%d)", err, len(got))
	}
	if _, err := os.Stat(statePath(target)); !os.IsNotExist(err) {
		t.Errorf("chunk state helper must be removed after commit; requests = %v", rs.snapshot())
	}
	for _, req := range rs.snapshot() {
		if strings.Contains(req, "bytes=0-") {
			t.Errorf("resumed run re-requested completed chunk 0: %s", req)
		}
	}
}

func TestChunkedFallbackWithoutRangeSupport(t *testing.T) {
	payload := makePayload(5 << 20)
	rs := &rangeServer{data: payload, support: false}
	srv := httptest.NewServer(http.HandlerFunc(rs.handler))
	defer srv.Close()

	dir := t.TempDir()
	task := Task{Path: "client.jar", URLs: []string{srv.URL + "/client.jar"}, SHA1: sha1Hex(payload), Size: int64(len(payload))}
	res, err := Run(context.Background(), dir, []Task{task}, Options{Workers: 2})
	if err != nil {
		t.Fatal(err)
	}
	if res.Downloaded != 1 || res.Failed != 0 {
		t.Fatalf("result = %+v", res)
	}
	got, err := os.ReadFile(filepath.Join(dir, "client.jar"))
	if err != nil || !bytes.Equal(got, payload) {
		t.Fatalf("content mismatch (err=%v)", err)
	}
}

func TestSingleStreamResume(t *testing.T) {
	payload := makePayload(4096)
	rs := &rangeServer{data: payload, support: true}
	srv := httptest.NewServer(http.HandlerFunc(rs.handler))
	defer srv.Close()

	dir := t.TempDir()
	target := filepath.Join(dir, "small.jar")
	if err := os.WriteFile(target+".part", payload[:1500], 0o644); err != nil {
		t.Fatal(err)
	}
	task := Task{Path: "small.jar", URLs: []string{srv.URL + "/small.jar"}, SHA1: sha1Hex(payload), Size: int64(len(payload))}
	res, err := Run(context.Background(), dir, []Task{task}, Options{Workers: 1})
	if err != nil {
		t.Fatal(err)
	}
	if res.Downloaded != 1 {
		t.Fatalf("result = %+v", res)
	}
	got, err := os.ReadFile(target)
	if err != nil || !bytes.Equal(got, payload) {
		t.Fatalf("content mismatch (err=%v)", err)
	}
	found := false
	for _, req := range rs.snapshot() {
		if strings.Contains(req, "bytes=1500-") {
			found = true
		}
	}
	if !found {
		t.Errorf("expected Range: bytes=1500-, got %v", rs.snapshot())
	}
}

func TestThrottleCapsBandwidth(t *testing.T) {
	th := newThrottle(256<<10, false)
	start := time.Now()
	for i := 0; i < 4; i++ {
		if err := th.wait(context.Background(), 64<<10); err != nil {
			t.Fatal(err)
		}
	}
	if elapsed := time.Since(start); elapsed < 300*time.Millisecond {
		t.Errorf("elapsed = %v, expected at least 300ms for 256KiB at 256KiB/s", elapsed)
	}
}
