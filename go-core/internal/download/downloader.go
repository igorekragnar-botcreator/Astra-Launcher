// Package download implements the parallel, checksum-verified file downloader
// used for client jars, libraries, natives, assets and log configs.
package download

import (
	"context"
	"crypto/sha1"
	"encoding/hex"
	"errors"
	"fmt"
	"io"
	"net/http"
	"os"
	"path"
	"path/filepath"
	"strings"
	"sync"
	"sync/atomic"
	"time"
)

const (
	// DefaultWorkers is the number of concurrent downloads used when Options.Workers is zero.
	DefaultWorkers = 16
	// MaxWorkers caps concurrency: mobile networks and Mojang's CDN rarely benefit from more.
	MaxWorkers = 16
	// DefaultRetries is the number of extra rounds after the first attempt.
	DefaultRetries = 3
	// DefaultTimeout bounds a single file download.
	DefaultTimeout = 5 * time.Minute
	progressEvery  = 100 * time.Millisecond
)

// Task is one file to download. Path is relative to the target directory and
// always uses forward slashes. URLs are tried in order (primary first, optional
// mirror second); every attempt is verified against SHA1/Size when provided.
type Task struct {
	Path string   `json:"path"`
	URLs []string `json:"urls"`
	SHA1 string   `json:"sha1,omitempty"`
	Size int64    `json:"size,omitempty"`
}

// Progress is a snapshot handed to Options.Progress.
type Progress struct {
	TotalFiles   int    `json:"totalFiles"`
	DoneFiles    int    `json:"doneFiles"`
	FailedFiles  int    `json:"failedFiles"`
	SkippedFiles int    `json:"skippedFiles"`
	TotalBytes   int64  `json:"totalBytes"`
	DoneBytes    int64  `json:"doneBytes"`
	CurrentPath  string `json:"currentPath,omitempty"`
}

// FileError describes a file that could not be downloaded or verified.
type FileError struct {
	Path string `json:"path"`
	Err  string `json:"err"`
}

// Result summarises a Run call. A non-nil error means the run was aborted
// (context cancelled or invalid input); individual file failures are reported
// in Errors with Failed > 0.
type Result struct {
	Downloaded int         `json:"downloaded"`
	Skipped    int         `json:"skipped"`
	Failed     int         `json:"failed"`
	Bytes      int64       `json:"bytes"`
	ElapsedMS  int64       `json:"elapsedMs"`
	Errors     []FileError `json:"errors,omitempty"`
}

// Options tunes a Run call. Zero values pick sensible mobile defaults.
type Options struct {
	Workers        int
	Retries        int
	Timeout        time.Duration
	Client         *http.Client
	UserAgent      string
	MaxBytesPerSec int64 // 0 = unlimited; token-bucket cap for large chunked downloads
	Adaptive       bool  // EWMA-based chunk concurrency and bandwidth adaptation
	Progress       func(Progress)
}

type outcome int

const (
	outcomeDownloaded outcome = iota
	outcomeSkipped
	outcomeFailed
)

type state struct {
	totalFiles   int
	totalBytes   int64
	doneFiles    atomic.Int64
	skippedFiles atomic.Int64
	failedFiles  atomic.Int64
	doneBytes    atomic.Int64 // bytes accounted for progress (includes skipped files)
	netBytes     atomic.Int64 // bytes actually downloaded from the network
	current      atomic.Value // string
	start        time.Time
	lastEmit     atomic.Int64
	throttle     *Throttle
}

// Run downloads tasks into dir using a bounded worker pool.
//
// A file is skipped when it already exists and matches Size (when known) and
// SHA1 (when known). Downloads go to "<file>.part" first, are verified while
// streaming, and only then renamed into place, so an interrupted run never
// leaves a half-written file under its final name.
func Run(ctx context.Context, dir string, tasks []Task, opts Options) (*Result, error) {
	start := time.Now()
	if strings.TrimSpace(dir) == "" {
		return nil, errors.New("download: empty target directory")
	}
	absDir, err := filepath.Abs(dir)
	if err != nil {
		return nil, err
	}
	if err := os.MkdirAll(absDir, 0o755); err != nil {
		return nil, err
	}

	clean := make([]Task, 0, len(tasks))
	for _, t := range tasks {
		rel, err := safeRel(t.Path)
		if err != nil {
			return nil, err
		}
		t.Path = rel
		t.SHA1 = strings.ToLower(strings.TrimSpace(t.SHA1))
		urls := make([]string, 0, len(t.URLs))
		for _, u := range t.URLs {
			if u = strings.TrimSpace(u); u != "" {
				urls = append(urls, u)
			}
		}
		t.URLs = urls
		clean = append(clean, t)
	}

	opts = withDefaults(opts, len(clean))
	st := &state{
		totalFiles: len(clean),
		start:      start,
		throttle:   newThrottle(opts.MaxBytesPerSec, opts.Adaptive),
	}
	for _, t := range clean {
		if t.Size > 0 {
			st.totalBytes += t.Size
		}
	}
	st.current.Store("")

	emit := func(force bool) {
		if opts.Progress == nil {
			return
		}
		now := time.Now().UnixNano()
		if !force {
			prev := st.lastEmit.Load()
			if now-prev < int64(progressEvery) {
				return
			}
			if !st.lastEmit.CompareAndSwap(prev, now) {
				return
			}
		} else {
			st.lastEmit.Store(now)
		}
		cur, _ := st.current.Load().(string)
		opts.Progress(Progress{
			TotalFiles:   st.totalFiles,
			DoneFiles:    int(st.doneFiles.Load()),
			FailedFiles:  int(st.failedFiles.Load()),
			SkippedFiles: int(st.skippedFiles.Load()),
			TotalBytes:   st.totalBytes,
			DoneBytes:    st.doneBytes.Load(),
			CurrentPath:  cur,
		})
	}

	var (
		mu      sync.Mutex
		errs    []FileError
		res     = &Result{}
		wg      sync.WaitGroup
		workers = opts.Workers
	)
	if workers > len(clean) {
		workers = len(clean)
	}
	jobs := make(chan Task)
	for i := 0; i < workers; i++ {
		wg.Add(1)
		go func() {
			defer wg.Done()
			for t := range jobs {
				if ctx.Err() != nil {
					return
				}
				st.current.Store(t.Path)
				kind, n, err := fetchOne(ctx, absDir, t, opts, st)
				switch kind {
				case outcomeDownloaded:
					st.doneFiles.Add(1)
					// progress bytes were already counted while streaming; netBytes is the real traffic
					st.netBytes.Add(n)
				case outcomeSkipped:
					st.skippedFiles.Add(1)
					st.doneFiles.Add(1)
					st.doneBytes.Add(n)
				case outcomeFailed:
					st.failedFiles.Add(1)
					st.doneFiles.Add(1)
				}
				if err != nil {
					mu.Lock()
					errs = append(errs, FileError{Path: t.Path, Err: err.Error()})
					mu.Unlock()
				}
				emit(false)
			}
		}()
	}

feed:
	for _, t := range clean {
		select {
		case <-ctx.Done():
			break feed
		case jobs <- t:
		}
	}
	close(jobs)
	wg.Wait()
	emit(true)

	res.Downloaded = int(st.doneFiles.Load()) - int(st.skippedFiles.Load()) - int(st.failedFiles.Load())
	res.Skipped = int(st.skippedFiles.Load())
	res.Failed = int(st.failedFiles.Load())
	res.Bytes = st.netBytes.Load()
	res.ElapsedMS = time.Since(start).Milliseconds()
	res.Errors = errs
	if ctx.Err() != nil {
		return res, ctx.Err()
	}
	return res, nil
}

func withDefaults(opts Options, taskCount int) Options {
	if opts.Workers <= 0 {
		opts.Workers = DefaultWorkers
	}
	if opts.Workers > MaxWorkers {
		opts.Workers = MaxWorkers
	}
	if taskCount > 0 && opts.Workers > taskCount {
		opts.Workers = taskCount
	}
	if opts.Retries < 0 {
		opts.Retries = 0
	}
	if opts.Retries == 0 {
		opts.Retries = DefaultRetries
	}
	if opts.Timeout <= 0 {
		opts.Timeout = DefaultTimeout
	}
	if opts.Client == nil {
		opts.Client = defaultClient(opts.Workers)
	}
	if opts.UserAgent == "" {
		opts.UserAgent = "AstraLauncher-GoCore/0.1"
	}
	return opts
}

func defaultClient(workers int) *http.Client {
	tr := http.DefaultTransport.(*http.Transport).Clone()
	tr.MaxIdleConns = workers * 2
	tr.MaxIdleConnsPerHost = workers
	tr.MaxConnsPerHost = workers
	tr.ResponseHeaderTimeout = 30 * time.Second
	tr.IdleConnTimeout = 60 * time.Second
	return &http.Client{Transport: tr, Timeout: DefaultTimeout}
}

// safeRel validates a task path and returns it cleaned with forward slashes.
// It rejects absolute paths and anything that could escape the target dir.
func safeRel(p string) (string, error) {
	raw := strings.ReplaceAll(strings.TrimSpace(p), "\\", "/")
	if raw == "" {
		return "", errors.New("download: empty task path")
	}
	c := path.Clean(raw)
	if strings.HasPrefix(c, "/") || c == "." || c == ".." || strings.HasPrefix(c, "../") {
		return "", fmt.Errorf("download: unsafe task path %q", p)
	}
	return c, nil
}

func fetchOne(ctx context.Context, dir string, t Task, opts Options, st *state) (outcome, int64, error) {
	final := filepath.Join(dir, filepath.FromSlash(t.Path))
	if ok, size := validExisting(final, t); ok {
		return outcomeSkipped, size, nil
	}
	if len(t.URLs) == 0 {
		return outcomeFailed, 0, errors.New("no urls")
	}
	if err := os.MkdirAll(filepath.Dir(final), 0o755); err != nil {
		return outcomeFailed, 0, err
	}
	var lastErr error
	for attempt := 0; attempt <= opts.Retries; attempt++ {
		if ctx.Err() != nil {
			return outcomeFailed, 0, ctx.Err()
		}
		if attempt > 0 {
			delay := time.Duration(attempt) * 500 * time.Millisecond
			if delay > 5*time.Second {
				delay = 5 * time.Second
			}
			select {
			case <-ctx.Done():
				return outcomeFailed, 0, ctx.Err()
			case <-time.After(delay):
			}
		}
		for _, u := range t.URLs {
			n, err := downloadOnce(ctx, opts.Client, u, final, t, opts.UserAgent, st)
			if err == nil {
				return outcomeDownloaded, n, nil
			}
			lastErr = err
			if ctx.Err() != nil {
				CleanupPartState(final)
				return outcomeFailed, 0, ctx.Err()
			}
			// A switch to a different candidate source invalidates any partial
			// resume state tied to the previous URL.
			if len(t.URLs) > 1 {
				CleanupPartState(final)
			}
		}
	}
	CleanupPartState(final)
	if lastErr == nil {
		lastErr = errors.New("download failed")
	}
	return outcomeFailed, 0, lastErr
}

func validExisting(final string, t Task) (bool, int64) {
	info, err := os.Stat(final)
	if err != nil || !info.Mode().IsRegular() {
		return false, 0
	}
	if t.Size > 0 && info.Size() != t.Size {
		return false, 0
	}
	if t.SHA1 == "" {
		return true, info.Size()
	}
	sum, err := FileSHA1(final)
	if err != nil {
		return false, 0
	}
	return strings.EqualFold(sum, t.SHA1), info.Size()
}

func downloadOnce(ctx context.Context, client *http.Client, url, final string, t Task, ua string, st *state) (int64, error) {
	// Resume a single-stream partial file when the server honours Range.
	if handled, n, err := downloadResumed(ctx, client, url, final, t, ua, st); handled {
		return n, err
	}
	// Large known-size files use parallel ranged chunks with persistent resume
	// state and adaptive throttling; fall back to a single stream if unhandled.
	if t.Size >= ChunkThreshold {
		handled, n, err := downloadChunked(ctx, client, url, final, t, ua, st, st.throttle)
		if handled {
			return n, err
		}
	}
	req, err := http.NewRequestWithContext(ctx, http.MethodGet, url, nil)
	if err != nil {
		return 0, err
	}
	if ua != "" {
		req.Header.Set("User-Agent", ua)
	}
	resp, err := client.Do(req)
	if err != nil {
		return 0, err
	}
	defer resp.Body.Close()
	if resp.StatusCode != http.StatusOK {
		return 0, fmt.Errorf("GET %s: unexpected status %s", url, resp.Status)
	}
	tmp := final + ".part"
	f, err := os.OpenFile(tmp, os.O_CREATE|os.O_WRONLY|os.O_TRUNC, 0o644)
	if err != nil {
		return 0, err
	}
	hasher := sha1.New()
	cw := &countingWriter{w: io.MultiWriter(f, hasher), st: st}
	n, copyErr := io.Copy(cw, resp.Body)
	closeErr := f.Close()
	if copyErr != nil {
		st.doneBytes.Add(-cw.n)
		_ = os.Remove(tmp)
		return 0, copyErr
	}
	if closeErr != nil {
		st.doneBytes.Add(-cw.n)
		_ = os.Remove(tmp)
		return 0, closeErr
	}
	if t.Size > 0 && n != t.Size {
		st.doneBytes.Add(-cw.n)
		_ = os.Remove(tmp)
		return 0, fmt.Errorf("size mismatch for %s: got %d, want %d", t.Path, n, t.Size)
	}
	if t.SHA1 != "" {
		sum := hex.EncodeToString(hasher.Sum(nil))
		if !strings.EqualFold(sum, t.SHA1) {
			st.doneBytes.Add(-cw.n)
			_ = os.Remove(tmp)
			return 0, fmt.Errorf("sha1 mismatch for %s: got %s, want %s", t.Path, sum, t.SHA1)
		}
	}
	if err := os.Rename(tmp, final); err != nil {
		st.doneBytes.Add(-cw.n)
		_ = os.Remove(tmp)
		return 0, err
	}
	CleanupPartState(final)
	return n, nil
}

type countingWriter struct {
	w  io.Writer
	st *state
	n  int64
}

func (c *countingWriter) Write(p []byte) (int, error) {
	n, err := c.w.Write(p)
	if n > 0 {
		c.n += int64(n)
		c.st.doneBytes.Add(int64(n))
	}
	return n, err
}

// FileSHA1 returns the lowercase hex SHA1 of a file.
func FileSHA1(path string) (string, error) {
	f, err := os.Open(path)
	if err != nil {
		return "", err
	}
	defer f.Close()
	h := sha1.New()
	if _, err := io.Copy(h, f); err != nil {
		return "", err
	}
	return hex.EncodeToString(h.Sum(nil)), nil
}
