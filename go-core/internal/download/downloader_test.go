package download

import (
	"context"
	"crypto/sha1"
	"encoding/hex"
	"errors"
	"fmt"
	"net/http"
	"net/http/httptest"
	"os"
	"path/filepath"
	"strings"
	"sync"
	"sync/atomic"
	"testing"
	"time"
)

func sha1Hex(b []byte) string {
	h := sha1.Sum(b)
	return hex.EncodeToString(h[:])
}

func TestRunParallelDownloadAndSkip(t *testing.T) {
	payloads := make(map[string][]byte)
	var mu sync.Mutex
	var hits atomic.Int64
	srv := httptest.NewServer(http.HandlerFunc(func(w http.ResponseWriter, r *http.Request) {
		hits.Add(1)
		name := strings.TrimPrefix(r.URL.Path, "/")
		mu.Lock()
		p, ok := payloads[name]
		mu.Unlock()
		if !ok {
			http.NotFound(w, r)
			return
		}
		_, _ = w.Write(p)
	}))
	defer srv.Close()

	const count = 40
	var tasks []Task
	var total int64
	for i := 0; i < count; i++ {
		name := fmt.Sprintf("libraries/file-%02d.jar", i)
		p := []byte(strings.Repeat(fmt.Sprintf("payload-%02d;", i), 64))
		mu.Lock()
		payloads[name] = p
		mu.Unlock()
		total += int64(len(p))
		tasks = append(tasks, Task{Path: name, URLs: []string{srv.URL + "/" + name}, SHA1: sha1Hex(p), Size: int64(len(p))})
	}

	dir := t.TempDir()
	var (
		pmu      sync.Mutex
		last     Progress
		progress int
	)
	res, err := Run(context.Background(), dir, tasks, Options{
		Workers: 16,
		Progress: func(p Progress) {
			pmu.Lock()
			last = p
			progress++
			pmu.Unlock()
		},
	})
	if err != nil {
		t.Fatalf("Run: %v", err)
	}
	if res.Downloaded != count || res.Failed != 0 || res.Skipped != 0 {
		t.Fatalf("result = %+v", res)
	}
	if res.Bytes != total {
		t.Errorf("Bytes = %d, want %d", res.Bytes, total)
	}
	for i, task := range tasks {
		data, err := os.ReadFile(filepath.Join(dir, filepath.FromSlash(task.Path)))
		if err != nil {
			t.Fatalf("task %d: %v", i, err)
		}
		if sha1Hex(data) != task.SHA1 {
			t.Errorf("task %d: sha1 mismatch", i)
		}
	}
	pmu.Lock()
	if last.DoneFiles != count || last.TotalFiles != count || last.DoneBytes != total {
		t.Errorf("final progress = %+v", last)
	}
	if progress == 0 {
		t.Error("progress callback was never called")
	}
	pmu.Unlock()

	// Second run: everything already valid -> skipped without network traffic.
	before := hits.Load()
	res2, err := Run(context.Background(), dir, tasks, Options{Workers: 16})
	if err != nil {
		t.Fatalf("second Run: %v", err)
	}
	if res2.Skipped != count || res2.Downloaded != 0 || res2.Failed != 0 {
		t.Fatalf("second result = %+v", res2)
	}
	if res2.Bytes != 0 {
		t.Errorf("second run Bytes = %d, want 0", res2.Bytes)
	}
	if got := hits.Load(); got != before {
		t.Errorf("second run made %d requests, want 0", got-before)
	}
}

func TestCorruptExistingFileIsRedownloaded(t *testing.T) {
	payload := []byte("correct content")
	srv := httptest.NewServer(http.HandlerFunc(func(w http.ResponseWriter, r *http.Request) {
		_, _ = w.Write(payload)
	}))
	defer srv.Close()

	dir := t.TempDir()
	task := Task{Path: "libs/a.jar", URLs: []string{srv.URL + "/a.jar"}, SHA1: sha1Hex(payload), Size: int64(len(payload))}
	target := filepath.Join(dir, "libs", "a.jar")
	if err := os.MkdirAll(filepath.Dir(target), 0o755); err != nil {
		t.Fatal(err)
	}
	if err := os.WriteFile(target, []byte("truncated"), 0o644); err != nil {
		t.Fatal(err)
	}
	res, err := Run(context.Background(), dir, []Task{task}, Options{Workers: 2})
	if err != nil {
		t.Fatal(err)
	}
	if res.Downloaded != 1 || res.Skipped != 0 {
		t.Fatalf("result = %+v", res)
	}
	got, err := os.ReadFile(target)
	if err != nil || string(got) != string(payload) {
		t.Fatalf("file content = %q, err = %v", got, err)
	}
}

func TestSHA1MismatchFailsWithoutLeavingFiles(t *testing.T) {
	srv := httptest.NewServer(http.HandlerFunc(func(w http.ResponseWriter, r *http.Request) {
		_, _ = w.Write([]byte("tampered payload"))
	}))
	defer srv.Close()

	dir := t.TempDir()
	task := Task{Path: "libs/b.jar", URLs: []string{srv.URL + "/b.jar"}, SHA1: strings.Repeat("0", 40)}
	res, err := Run(context.Background(), dir, []Task{task}, Options{Workers: 1, Retries: 1})
	if err != nil {
		t.Fatal(err)
	}
	if res.Failed != 1 || res.Downloaded != 0 || len(res.Errors) != 1 {
		t.Fatalf("result = %+v", res)
	}
	if !strings.Contains(res.Errors[0].Err, "sha1 mismatch") {
		t.Errorf("error = %q", res.Errors[0].Err)
	}
	if _, err := os.Stat(filepath.Join(dir, "libs", "b.jar")); !os.IsNotExist(err) {
		t.Errorf("final file must not exist after checksum failure")
	}
	if _, err := os.Stat(filepath.Join(dir, "libs", "b.jar.part")); !os.IsNotExist(err) {
		t.Errorf(".part file must be removed after checksum failure")
	}
}

func TestMirrorFallback(t *testing.T) {
	payload := []byte("from mirror")
	bad := httptest.NewServer(http.HandlerFunc(func(w http.ResponseWriter, r *http.Request) {
		http.Error(w, "boom", http.StatusBadGateway)
	}))
	defer bad.Close()
	good := httptest.NewServer(http.HandlerFunc(func(w http.ResponseWriter, r *http.Request) {
		_, _ = w.Write(payload)
	}))
	defer good.Close()

	dir := t.TempDir()
	task := Task{
		Path: "libs/c.jar",
		URLs: []string{bad.URL + "/c.jar", good.URL + "/c.jar"},
		SHA1: sha1Hex(payload),
		Size: int64(len(payload)),
	}
	res, err := Run(context.Background(), dir, []Task{task}, Options{Workers: 1, Retries: 0})
	if err != nil {
		t.Fatal(err)
	}
	if res.Downloaded != 1 || res.Failed != 0 {
		t.Fatalf("result = %+v", res)
	}
}

func TestUnsafePathRejected(t *testing.T) {
	for _, p := range []string{"../evil.jar", "/etc/passwd", "a/../../b", ""} {
		if _, err := Run(context.Background(), t.TempDir(), []Task{{Path: p, URLs: []string{"http://127.0.0.1:1/x"}}}, Options{Workers: 1}); err == nil {
			t.Errorf("path %q: expected error", p)
		}
	}
}

func TestCancelledContextAborts(t *testing.T) {
	ctx, cancel := context.WithCancel(context.Background())
	cancel()
	dir := t.TempDir()
	tasks := []Task{{Path: "a.jar", URLs: []string{"http://127.0.0.1:1/a.jar"}}}
	res, err := Run(ctx, dir, tasks, Options{Workers: 1})
	if !errors.Is(err, context.Canceled) {
		t.Fatalf("err = %v, want context.Canceled", err)
	}
	if res == nil || res.Downloaded != 0 {
		t.Fatalf("result = %+v", res)
	}
}

func TestThrottledProgressStillDeliversFinal(t *testing.T) {
	srv := httptest.NewServer(http.HandlerFunc(func(w http.ResponseWriter, r *http.Request) {
		time.Sleep(15 * time.Millisecond)
		_, _ = w.Write([]byte("x"))
	}))
	defer srv.Close()
	var tasks []Task
	for i := 0; i < 8; i++ {
		tasks = append(tasks, Task{Path: fmt.Sprintf("f%d", i), URLs: []string{srv.URL + "/"}})
	}
	var mu sync.Mutex
	calls := 0
	var final Progress
	res, err := Run(context.Background(), t.TempDir(), tasks, Options{
		Workers: 8,
		Progress: func(p Progress) {
			mu.Lock()
			calls++
			final = p
			mu.Unlock()
		},
	})
	if err != nil {
		t.Fatal(err)
	}
	if res.Downloaded != 8 {
		t.Fatalf("result = %+v", res)
	}
	mu.Lock()
	defer mu.Unlock()
	if calls == 0 || final.DoneFiles != 8 {
		t.Errorf("progress calls = %d, final = %+v", calls, final)
	}
}
