package download

import (
	"context"
	"encoding/json"
	"errors"
	"fmt"
	"io"
	"math"
	"net/http"
	"os"
	"path/filepath"
	"strconv"
	"strings"
	"sync"
	"sync/atomic"
	"time"
)

const (
	// ChunkThreshold is the minimum file size that triggers parallel ranged
	// downloads. Smaller files are cheaper to fetch in one request.
	ChunkThreshold int64 = 4 << 20 // 4 MiB
	// ChunkSize is the preferred size of one byte-range request.
	ChunkSize int64 = 1 << 20 // 1 MiB
	// MaxChunks bounds the number of chunk requests per file.
	MaxChunks = 64
	// MinChunkWorkers / MaxChunkWorkers are the adaptive concurrency bounds
	// for a single large file.
	MinChunkWorkers = 2
	MaxChunkWorkers = 6
)

// Throttle is a stdlib-only token bucket plus adaptive concurrency controller.
// It gently caps bandwidth when the network slows down or errors appear, and
// opens up when measured throughput improves.
type Throttle struct {
	mu             sync.Mutex
	rate           float64 // bytes/sec, 0 = unlimited
	burst          float64
	tokens         float64
	last           time.Time
	ewmaBPS        float64
	workers        int
	lastAdjust     time.Time
	consecutiveErr int
}

func newThrottle(maxBytesPerSec int64, adaptive bool) *Throttle {
	t := &Throttle{
		rate:       float64(maxBytesPerSec),
		burst:      float64(maxBytesPerSec) / 4,
		workers:    MinChunkWorkers,
		last:       time.Now(),
		lastAdjust: time.Now(),
	}
	if t.burst < 64<<10 {
		t.burst = 64 << 10
	}
	t.tokens = t.burst
	if !adaptive {
		t.workers = MaxChunkWorkers
	}
	return t
}

// wait blocks until n bytes are allowed by the token bucket.
func (t *Throttle) wait(ctx context.Context, n int64) error {
	t.mu.Lock()
	if t.rate <= 0 {
		t.mu.Unlock()
		return nil
	}
	now := time.Now()
	elapsed := now.Sub(t.last).Seconds()
	t.last = now
	t.tokens = math.Min(t.burst, t.tokens+elapsed*t.rate)
	need := float64(n)
	if t.tokens >= need {
		t.tokens -= need
		t.mu.Unlock()
		return nil
	}
	deficit := need - t.tokens
	t.tokens = 0
	wait := time.Duration(deficit / t.rate * float64(time.Second))
	t.mu.Unlock()
	if wait <= 0 {
		return nil
	}
	timer := time.NewTimer(wait)
	defer timer.Stop()
	select {
	case <-ctx.Done():
		return ctx.Err()
	case <-timer.C:
		return nil
	}
}

func (t *Throttle) observe(bytes int64, dur time.Duration, failed bool, adaptive bool) {
	if !adaptive || dur <= 0 {
		return
	}
	t.mu.Lock()
	defer t.mu.Unlock()
	sample := float64(bytes) / dur.Seconds()
	if t.ewmaBPS == 0 {
		t.ewmaBPS = sample
	} else {
		t.ewmaBPS = 0.7*t.ewmaBPS + 0.3*sample
	}
	if failed {
		t.consecutiveErr++
	} else {
		t.consecutiveErr = 0
	}
	if time.Since(t.lastAdjust) < 2*time.Second {
		return
	}
	t.lastAdjust = time.Now()
	switch {
	case t.consecutiveErr >= 2 || t.ewmaBPS < 200<<10:
		t.workers = MinChunkWorkers
		if t.rate > 0 {
			t.rate = math.Max(float64(512<<10), t.rate*0.7)
			t.burst = math.Max(float64(64<<10), t.rate/4)
		}
	case t.ewmaBPS > 4<<20:
		t.workers = MaxChunkWorkers
		if t.rate > 0 {
			t.rate = math.Min(float64(64<<20), t.rate*1.2)
			t.burst = t.rate / 4
		}
	default:
		t.workers = (MinChunkWorkers + MaxChunkWorkers) / 2
	}
}

func (t *Throttle) concurrency() int {
	t.mu.Lock()
	defer t.mu.Unlock()
	return t.workers
}

type chunkRange struct {
	Start int64 `json:"start"`
	End   int64 `json:"end"`
	Done  bool  `json:"done"`
}

type chunkState struct {
	URL          string       `json:"url"`
	Size         int64        `json:"size"`
	ChunkSize    int64        `json:"chunkSize"`
	ETag         string       `json:"etag,omitempty"`
	LastModified string       `json:"lastModified,omitempty"`
	Chunks       []chunkRange `json:"chunks"`
}

type rangeProbe struct {
	size         int64
	etag         string
	lastModified string
	supported    bool
}

// probeRange asks the server whether byte-range requests are supported and
// learns the exact file size. Falls back to a 1-byte GET when HEAD is rejected.
func probeRange(ctx context.Context, client *http.Client, url, ua string) (rangeProbe, error) {
	headReq, err := http.NewRequestWithContext(ctx, http.MethodHead, url, nil)
	if err != nil {
		return rangeProbe{}, err
	}
	if ua != "" {
		headReq.Header.Set("User-Agent", ua)
	}
	resp, err := client.Do(headReq)
	if err == nil {
		_, _ = io.Copy(io.Discard, io.LimitReader(resp.Body, 1))
		_ = resp.Body.Close()
		if resp.StatusCode == http.StatusOK {
			size := resp.ContentLength
			if size <= 0 {
				if n, err := strconv.ParseInt(resp.Header.Get("Content-Length"), 10, 64); err == nil {
					size = n
				}
			}
			accept := strings.ToLower(resp.Header.Get("Accept-Ranges"))
			if size > 0 && (strings.Contains(accept, "bytes") || resp.Header.Get("ETag") != "") {
				return rangeProbe{
					size:         size,
					etag:         resp.Header.Get("ETag"),
					lastModified: resp.Header.Get("Last-Modified"),
					supported:    true,
				}, nil
			}
			return rangeProbe{size: size}, nil
		}
	}

	getReq, err := http.NewRequestWithContext(ctx, http.MethodGet, url, nil)
	if err != nil {
		return rangeProbe{}, err
	}
	if ua != "" {
		getReq.Header.Set("User-Agent", ua)
	}
	getReq.Header.Set("Range", "bytes=0-0")
	resp, err = client.Do(getReq)
	if err != nil {
		return rangeProbe{}, err
	}
	defer resp.Body.Close()
	if resp.StatusCode != http.StatusPartialContent {
		_, _ = io.Copy(io.Discard, io.LimitReader(resp.Body, 1))
		return rangeProbe{size: resp.ContentLength}, nil
	}
	cr := resp.Header.Get("Content-Range")
	total, ok := parseContentRangeTotal(cr)
	if !ok {
		return rangeProbe{}, errors.New("download: partial response without total content-range")
	}
	return rangeProbe{
		size:         total,
		etag:         resp.Header.Get("ETag"),
		lastModified: resp.Header.Get("Last-Modified"),
		supported:    true,
	}, nil
}

func parseContentRangeTotal(cr string) (int64, bool) {
	// Format: "bytes 0-0/12345" or "bytes 0-0/*"
	i := strings.LastIndexByte(cr, '/')
	if i < 0 {
		return 0, false
	}
	n, err := strconv.ParseInt(strings.TrimSpace(cr[i+1:]), 10, 64)
	return n, err == nil && n > 0
}

func parseContentRangeStart(cr string) (int64, bool) {
	if !strings.HasPrefix(cr, "bytes ") {
		return 0, false
	}
	spec := strings.TrimPrefix(cr, "bytes ")
	dash := strings.IndexByte(spec, '-')
	if dash <= 0 {
		return 0, false
	}
	n, err := strconv.ParseInt(spec[:dash], 10, 64)
	return n, err == nil
}

func chunkSizeFor(size int64) int64 {
	cs := ChunkSize
	if size > cs*MaxChunks {
		cs = (size + MaxChunks - 1) / MaxChunks
	}
	return cs
}

func statePath(final string) string { return final + ".part.json" }

func loadChunkState(path string, p rangeProbe, url string, chunkSize int64) (*chunkState, error) {
	data, err := os.ReadFile(path)
	if err != nil {
		return nil, err
	}
	var s chunkState
	if err := json.Unmarshal(data, &s); err != nil {
		return nil, err
	}
	if s.URL != url || s.Size != p.size || s.ChunkSize != chunkSize {
		return nil, errors.New("download: chunk state does not match server")
	}
	if p.etag != "" && s.ETag != "" && s.ETag != p.etag {
		return nil, errors.New("download: server ETag changed")
	}
	if len(s.Chunks) == 0 {
		return nil, errors.New("download: empty chunk state")
	}
	return &s, nil
}

func saveChunkState(path string, s *chunkState) error {
	data, err := json.Marshal(s)
	if err != nil {
		return err
	}
	tmp := path + ".tmp"
	if err := os.WriteFile(tmp, data, 0o644); err != nil {
		return err
	}
	return os.Rename(tmp, path)
}

func buildChunks(size, chunkSize int64) []chunkRange {
	chunks := make([]chunkRange, 0, (size+chunkSize-1)/chunkSize)
	for start := int64(0); start < size; start += chunkSize {
		end := start + chunkSize - 1
		if end >= size {
			end = size - 1
		}
		chunks = append(chunks, chunkRange{Start: start, End: end})
	}
	return chunks
}

// downloadChunked fetches large files in parallel byte ranges with persistent
// resume state and adaptive throttling. It returns false if the server does not
// support range requests so the caller can use the single-stream path.
func downloadChunked(ctx context.Context, client *http.Client, url, final string, t Task, ua string, st *state, throttle *Throttle) (bool, int64, error) {
	p, err := probeRange(ctx, client, url, ua)
	if err != nil {
		return false, 0, err
	}
	if !p.supported {
		return false, 0, nil
	}
	// Only take the chunked path when the size is known to be large, or when
	// the task declares a large expected size and the server agrees.
	if p.size < ChunkThreshold && t.Size < ChunkThreshold {
		return false, 0, nil
	}
	if t.Size > 0 && t.Size != p.size {
		return false, 0, fmt.Errorf("size mismatch for %s: server %d, want %d", t.Path, p.size, t.Size)
	}

	chunkSize := chunkSizeFor(p.size)
	part := final + ".part"
	meta := statePath(final)

	var s *chunkState
	if existing, err := loadChunkState(meta, p, url, chunkSize); err == nil {
		s = existing
	} else {
		s = &chunkState{
			URL:          url,
			Size:         p.size,
			ChunkSize:    chunkSize,
			ETag:         p.etag,
			LastModified: p.lastModified,
			Chunks:       buildChunks(p.size, chunkSize),
		}
	}

	f, err := os.OpenFile(part, os.O_CREATE|os.O_RDWR, 0o644)
	if err != nil {
		return true, 0, err
	}
	if err := f.Truncate(p.size); err != nil {
		_ = f.Close()
		return true, 0, err
	}
	if err := saveChunkState(meta, s); err != nil {
		_ = f.Close()
		return true, 0, err
	}

	var (
		mu        sync.Mutex
		written   atomic.Int64
		chunkJobs = make(chan int)
		wg        sync.WaitGroup
		firstErr  error
		childCtx, childCancel = context.WithCancel(ctx)
	)
	defer childCancel()

	workers := throttle.concurrency()
	if workers > len(s.Chunks) {
		workers = len(s.Chunks)
	}
	for i := 0; i < workers; i++ {
		wg.Add(1)
		go func() {
			defer wg.Done()
			for idx := range chunkJobs {
				if childCtx.Err() != nil {
					return
				}
				c := s.Chunks[idx]
				start := time.Now()
				n, err := fetchChunk(childCtx, client, url, f, c, ua, throttle)
				if err != nil {
					mu.Lock()
					if firstErr == nil {
						firstErr = err
					}
					mu.Unlock()
					childCancel()
					throttle.observe(0, time.Since(start), true, true)
					return
				}
				throttle.observe(n, time.Since(start), false, true)
				written.Add(n)
				st.doneBytes.Add(n)
				mu.Lock()
				s.Chunks[idx].Done = true
				_ = saveChunkState(meta, s)
				mu.Unlock()
			}
		}()
	}

	pending := 0
	for i := range s.Chunks {
		if !s.Chunks[i].Done {
			pending++
		}
	}
feed:
	for i := range s.Chunks {
		if s.Chunks[i].Done {
			continue
		}
		select {
		case <-childCtx.Done():
			break feed
		case chunkJobs <- i:
		}
	}
	close(chunkJobs)
	wg.Wait()
	closeErr := f.Close()

	if childCtx.Err() != nil || firstErr != nil {
		st.doneBytes.Add(-written.Load())
		err := firstErr
		if err == nil {
			err = childCtx.Err()
		}
		return true, 0, err
	}
	if closeErr != nil {
		st.doneBytes.Add(-written.Load())
		return true, 0, closeErr
	}

	// Verify the assembled file once, then atomically publish it.
	if t.SHA1 != "" {
		sum, err := FileSHA1(part)
		if err != nil {
			st.doneBytes.Add(-written.Load())
			return true, 0, err
		}
		if !strings.EqualFold(sum, t.SHA1) {
			st.doneBytes.Add(-written.Load())
			_ = os.Remove(part)
			_ = os.Remove(meta)
			return true, 0, fmt.Errorf("sha1 mismatch for %s: got %s, want %s", t.Path, sum, t.SHA1)
		}
	}
	if err := os.Rename(part, final); err != nil {
		st.doneBytes.Add(-written.Load())
		return true, 0, err
	}
	_ = os.Remove(meta)
	return true, written.Load(), nil
}

func fetchChunk(ctx context.Context, client *http.Client, url string, f *os.File, c chunkRange, ua string, throttle *Throttle) (int64, error) {
	req, err := http.NewRequestWithContext(ctx, http.MethodGet, url, nil)
	if err != nil {
		return 0, err
	}
	if ua != "" {
		req.Header.Set("User-Agent", ua)
	}
	req.Header.Set("Range", fmt.Sprintf("bytes=%d-%d", c.Start, c.End))
	resp, err := client.Do(req)
	if err != nil {
		return 0, err
	}
	defer resp.Body.Close()
	if resp.StatusCode != http.StatusPartialContent {
		return 0, fmt.Errorf("chunk %d-%d: unexpected status %s", c.Start, c.End, resp.Status)
	}
	if start, ok := parseContentRangeStart(resp.Header.Get("Content-Range")); !ok || start != c.Start {
		return 0, fmt.Errorf("chunk %d-%d: unexpected content-range %q", c.Start, c.End, resp.Header.Get("Content-Range"))
	}
	want := c.End - c.Start + 1
	var total int64
	buf := make([]byte, 32<<10)
	for {
		n, readErr := resp.Body.Read(buf)
		if n > 0 {
			if err := throttle.wait(ctx, int64(n)); err != nil {
				return total, err
			}
			off := c.Start + total
			if int64(n) > want-total {
				return total, fmt.Errorf("chunk %d-%d: server sent more than requested", c.Start, c.End)
			}
			if _, err := f.WriteAt(buf[:n], off); err != nil {
				return total, err
			}
			total += int64(n)
		}
		if readErr == io.EOF {
			break
		}
		if readErr != nil {
			return total, readErr
		}
	}
	if total != want {
		return total, fmt.Errorf("chunk %d-%d: short read %d, want %d", c.Start, c.End, total, want)
	}
	return total, nil
}

// downloadResumed continues an existing single-stream .part file using a Range
// request. Returns false when resuming is not possible so the caller restarts.
func downloadResumed(ctx context.Context, client *http.Client, url, final string, t Task, ua string, st *state) (bool, int64, error) {
	if t.Size <= 0 {
		return false, 0, nil
	}
	part := final + ".part"
	info, err := os.Stat(part)
	if err != nil || !info.Mode().IsRegular() || info.Size() <= 0 || info.Size() >= t.Size {
		return false, 0, nil
	}
	offset := info.Size()
	req, err := http.NewRequestWithContext(ctx, http.MethodGet, url, nil)
	if err != nil {
		return false, 0, err
	}
	if ua != "" {
		req.Header.Set("User-Agent", ua)
	}
	req.Header.Set("Range", fmt.Sprintf("bytes=%d-", offset))
	resp, err := client.Do(req)
	if err != nil {
		return false, 0, err
	}
	defer resp.Body.Close()
	if resp.StatusCode != http.StatusPartialContent {
		_, _ = io.Copy(io.Discard, io.LimitReader(resp.Body, 1))
		return false, 0, nil
	}
	if start, ok := parseContentRangeStart(resp.Header.Get("Content-Range")); !ok || start != offset {
		return false, 0, nil
	}
	f, err := os.OpenFile(part, os.O_WRONLY|os.O_APPEND, 0o644)
	if err != nil {
		return false, 0, err
	}
	var added int64
	cw := &countingWriter{w: f, st: st}
	n, copyErr := io.Copy(cw, resp.Body)
	closeErr := f.Close()
	if copyErr != nil || closeErr != nil {
		st.doneBytes.Add(-cw.n)
		return false, 0, firstNonNil(copyErr, closeErr)
	}
	added = n
	if offset+added != t.Size {
		st.doneBytes.Add(-cw.n)
		return true, 0, fmt.Errorf("resumed size mismatch for %s: got %d, want %d", t.Path, offset+added, t.Size)
	}
	if t.SHA1 != "" {
		sum, err := FileSHA1(part)
		if err != nil {
			st.doneBytes.Add(-cw.n)
			return true, 0, err
		}
		if !strings.EqualFold(sum, t.SHA1) {
			st.doneBytes.Add(-cw.n)
			_ = os.Remove(part)
			return true, 0, fmt.Errorf("sha1 mismatch for %s: got %s, want %s", t.Path, sum, t.SHA1)
		}
	}
	if err := os.Rename(part, final); err != nil {
		st.doneBytes.Add(-cw.n)
		return true, 0, err
	}
	CleanupPartState(final)
	return true, added, nil
}

func firstNonNil(errs ...error) error {
	for _, e := range errs {
		if e != nil {
			return e
		}
	}
	return nil
}

// partMetaPath returns the helper path for single-stream resume metadata.
func partMetaPath(final string) string { return final + ".part.meta" }

// CleanupPartState removes stale resume helpers for a target file.
func CleanupPartState(final string) {
	_ = os.Remove(final + ".part")
	_ = os.Remove(statePath(final))
	_ = os.Remove(partMetaPath(final))
}

// Ensure dir exists for the helper file (kept exported for CLI/bridge callers).
func PartStateDir(final string) string { return filepath.Dir(final) }
