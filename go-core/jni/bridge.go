//go:build android && cgo

package main

import (
	"context"
	"encoding/json"
	"fmt"
	"path/filepath"
	"runtime"
	"strings"
	"runtime/debug"
	"sync"
	"time"

	"github.com/igorekragnar-botcreator/Astra-Launcher/go-core/core"
	"github.com/igorekragnar-botcreator/Astra-Launcher/go-core/internal/download"
	"github.com/igorekragnar-botcreator/Astra-Launcher/go-core/internal/game"
	"github.com/igorekragnar-botcreator/Astra-Launcher/go-core/internal/installer"
	"github.com/igorekragnar-botcreator/Astra-Launcher/go-core/internal/javaruntime"
	"github.com/igorekragnar-botcreator/Astra-Launcher/go-core/internal/launch"
	"github.com/igorekragnar-botcreator/Astra-Launcher/go-core/internal/manifest"
)

// emitHook is installed by export.go and calls back into Kotlin.
var emitHook func(string)

var (
	mu        sync.Mutex
	filesDir  string
	sessions  = map[string]*game.Session{}
	downloads = map[string]context.CancelFunc{}
)

// envelope is the JSON object delivered to CoreCallback.onEvent.
type envelope struct {
	Type      string `json:"type"`
	TaskID    string `json:"taskId,omitempty"`
	SessionID string `json:"sessionId,omitempty"`
	Data      any    `json:"data,omitempty"`
}

func emit(typ, taskID, sessionID string, data any) {
	if emitHook == nil {
		return
	}
	b, err := json.Marshal(envelope{Type: typ, TaskID: taskID, SessionID: sessionID, Data: data})
	if err != nil {
		return
	}
	emitHook(string(b))
}

func fail(err error) string {
	b, _ := json.Marshal(map[string]string{"error": err.Error()})
	return string(b)
}

func failMsg(format string, args ...any) string {
	return fail(fmt.Errorf(format, args...))
}

func mustJSON(v any) string {
	b, err := json.Marshal(v)
	if err != nil {
		return fail(err)
	}
	return string(b)
}

func bridgeVersion() string {
	return mustJSON(map[string]any{
		"coreVersion": core.Version,
		"goVersion":   runtime.Version(),
		"goos":        runtime.GOOS,
		"goarch":      runtime.GOARCH,
		"numCPU":      runtime.NumCPU(),
		"gomaxprocs":  runtime.GOMAXPROCS(0),
	})
}

func bridgeInit(dir string) string {
	mu.Lock()
	filesDir = dir
	mu.Unlock()
	// The game runs in its own process; keep the launcher-side Go heap small.
	debug.SetGCPercent(50)
	debug.SetMemoryLimit(96 << 20)
	return bridgeVersion()
}

func bridgeResolve(reqJSON string) string {
	var req struct {
		VersionJSON string `json:"versionJson"`
		ParentJSON  string `json:"parentJson"`
	}
	if err := json.Unmarshal([]byte(reqJSON), &req); err != nil {
		return fail(err)
	}
	if req.VersionJSON == "" {
		return failMsg("core: versionJson is required")
	}
	resolved, err := core.Resolve(req.VersionJSON, req.ParentJSON)
	if err != nil {
		return fail(err)
	}
	return mustJSON(resolved)
}

func bridgePlanDownload(reqJSON string) string {
	var req struct {
		VersionJSON string          `json:"versionJson"`
		ParentJSON  string          `json:"parentJson"`
		Resolved    json.RawMessage `json:"resolved"`
		Root        string          `json:"root"`
		AssetIndex  string          `json:"assetIndex"`
		Mirror      bool            `json:"mirror"`
		OS          string          `json:"os"`
		Arch        string          `json:"arch"`
	}
	if err := json.Unmarshal([]byte(reqJSON), &req); err != nil {
		return fail(err)
	}
	var resolved *manifest.Resolved
	switch {
	case len(req.Resolved) > 0:
		var v manifest.Resolved
		if err := json.Unmarshal(req.Resolved, &v); err != nil {
			return fail(err)
		}
		resolved = &v
	case req.VersionJSON != "":
		v, err := core.Resolve(req.VersionJSON, req.ParentJSON)
		if err != nil {
			return fail(err)
		}
		resolved = v
	default:
		return failMsg("core: either resolved or versionJson is required")
	}
	if req.Root == "" {
		return failMsg("core: root is required")
	}
	plan, err := core.PlanFor(resolved, core.NewDirs(req.Root), req.AssetIndex, core.PlanOptions{
		Env:    manifest.Env{OS: req.OS, Arch: req.Arch},
		Mirror: req.Mirror,
	})
	if err != nil {
		return fail(err)
	}
	return mustJSON(plan)
}

func bridgeDownload(taskID, reqJSON string) string {
	var req core.DownloadRequest
	if err := json.Unmarshal([]byte(reqJSON), &req); err != nil {
		return fail(err)
	}
	if taskID == "" {
		taskID = fmt.Sprintf("download-%d", time.Now().UnixMilli())
	}
	ctx, cancel := context.WithCancel(context.Background())
	mu.Lock()
	downloads[taskID] = cancel
	mu.Unlock()
	defer func() {
		mu.Lock()
		delete(downloads, taskID)
		mu.Unlock()
		cancel()
	}()

	var pmu sync.Mutex
	last := time.Time{}
	progress := func(p download.Progress) {
		pmu.Lock()
		defer pmu.Unlock()
		if time.Since(last) < 100*time.Millisecond {
			return
		}
		last = time.Now()
		emit("download_progress", taskID, "", p)
	}

	res, err := core.Download(ctx, req, progress)
	if err != nil {
		if res != nil {
			emit("download_done", taskID, "", res)
		}
		return fail(err)
	}
	emit("download_done", taskID, "", res)
	return mustJSON(res)
}

func bridgeCancel(taskID string) {
	mu.Lock()
	cancel := downloads[taskID]
	mu.Unlock()
	if cancel != nil {
		cancel()
	}
}

func bridgeBuildLaunch(reqJSON string) string {
	var req core.LaunchRequest
	if err := json.Unmarshal([]byte(reqJSON), &req); err != nil {
		return fail(err)
	}
	cmd, err := core.BuildLaunch(req)
	if err != nil {
		return fail(err)
	}
	return mustJSON(cmd)
}

// bridgeLaunchPolicy is the authoritative runtime source of truth for heap and
// G1GC flags in the real Android launch flow (VMLauncher still hosts the JVM in
// process, so only the argument policy is delegated to Go).
func bridgeLaunchPolicy(reqJSON string) string {
	var req struct {
		Mode        string `json:"mode,omitempty"`
		RamMb       int    `json:"ramMb,omitempty"`
		DeviceRamMb int    `json:"deviceRamMb,omitempty"`
		GCProfile   string `json:"gcProfile,omitempty"`
	}
	if err := json.Unmarshal([]byte(reqJSON), &req); err != nil {
		return fail(err)
	}
	cfg := launch.MemoryConfig{
		Mode:        launch.MemoryMode(req.Mode),
		DeviceRAMMB: req.DeviceRamMb,
	}
	if req.Mode == "manual" || (req.Mode == "" && req.RamMb > 0) {
		cfg.Mode = launch.MemoryManual
		cfg.MaxMB = req.RamMb
		cfg.MinMB = req.RamMb
	}
	plan, err := launch.PlanMemory(cfg)
	if err != nil {
		return fail(err)
	}
	profile := launch.NormalizeGCProfile(req.GCProfile)
	jvmArgs := append([]string{
		fmt.Sprintf("-Xms%dM", plan.XmsMB),
		fmt.Sprintf("-Xmx%dM", plan.XmxMB),
	}, launch.GCArgs(profile)...)
	return mustJSON(map[string]any{
		"xmsMb":     plan.XmsMB,
		"xmxMb":     plan.XmxMB,
		"mode":      plan.Mode,
		"reason":    plan.Reason,
		"gcProfile": string(profile),
		"jvmArgs":   jvmArgs,
		"source":    "go-core",
	})
}

// bridgeDownloadSingle runs the enhanced chunked/resumable downloader for one
// absolute target file. Used by the real Kotlin FileDownloader path with a
// fallback to the existing Kotlin/Rust engine.
func bridgeDownloadSingle(taskID, reqJSON string) string {
	var req struct {
		URL            string   `json:"url,omitempty"`
		URLs           []string `json:"urls,omitempty"`
		Target         string   `json:"target"`
		SHA1           string   `json:"sha1,omitempty"`
		Size           int64    `json:"size,omitempty"`
		Adaptive       bool     `json:"adaptive,omitempty"`
		MaxBytesPerSec int64    `json:"maxBytesPerSec,omitempty"`
	}
	if err := json.Unmarshal([]byte(reqJSON), &req); err != nil {
		return fail(err)
	}
	if strings.TrimSpace(req.Target) == "" {
		return failMsg("core: target is required")
	}
	urls := req.URLs
	if req.URL != "" {
		urls = append([]string{req.URL}, urls...)
	}
	if len(urls) == 0 {
		return failMsg("core: at least one url is required")
	}
	absTarget, err := filepath.Abs(req.Target)
	if err != nil {
		return fail(err)
	}
	if taskID == "" {
		taskID = fmt.Sprintf("file-%d", time.Now().UnixNano())
	}
	ctx, cancel := context.WithCancel(context.Background())
	mu.Lock()
	downloads[taskID] = cancel
	mu.Unlock()
	defer func() {
		mu.Lock()
		delete(downloads, taskID)
		mu.Unlock()
		cancel()
	}()

	var pmu sync.Mutex
	last := time.Time{}
	progress := func(p download.Progress) {
		pmu.Lock()
		defer pmu.Unlock()
		if time.Since(last) < 100*time.Millisecond {
			return
		}
		last = time.Now()
		emit("download_progress", taskID, "", p)
	}
	res, err := core.Download(ctx, core.DownloadRequest{
		Dir: filepath.Dir(absTarget),
		Tasks: []download.Task{{
			Path: filepath.Base(absTarget),
			URLs: urls,
			SHA1: req.SHA1,
			Size: req.Size,
		}},
		Workers:        1,
		Adaptive:       req.Adaptive,
		MaxBytesPerSec: req.MaxBytesPerSec,
	}, progress)
	if err != nil {
		return fail(err)
	}
	if res.Failed > 0 && len(res.Errors) > 0 {
		return failMsg("core: %s", res.Errors[0].Err)
	}
	emit("download_done", taskID, "", res)
	return mustJSON(res)
}

func bridgeStartGame(reqJSON string) string {
	var req struct {
		SessionID string         `json:"sessionId"`
		Command   launch.Command `json:"command"`
		Dir       string         `json:"dir"`
		Env       []string       `json:"env"`
		LogFile   string         `json:"logFile"`
		CrashDir  string         `json:"crashDir"`
		RingLines int            `json:"ringLines"`
	}
	if err := json.Unmarshal([]byte(reqJSON), &req); err != nil {
		return fail(err)
	}
	if req.Command.JavaPath == "" {
		return failMsg("core: command.javaPath is required")
	}
	id := req.SessionID
	if id == "" {
		id = fmt.Sprintf("session-%d", time.Now().UnixMilli())
	}
	dir := req.Dir
	if dir == "" {
		dir = req.Command.WorkDir
	}
	spec := game.Spec{
		ID:        id,
		JavaPath:  req.Command.JavaPath,
		Args:      req.Command.Args,
		Dir:       dir,
		Env:       req.Env,
		LogFile:   req.LogFile,
		CrashDir:  req.CrashDir,
		RingLines: req.RingLines,
		Emit: func(ev game.Event) {
			emit("game_"+ev.Type, "", id, ev)
		},
	}
	s, err := game.Start(spec)
	if err != nil {
		return fail(err)
	}
	mu.Lock()
	sessions[id] = s
	mu.Unlock()
	go func() {
		<-s.Done()
		mu.Lock()
		delete(sessions, id)
		mu.Unlock()
	}()
	return mustJSON(map[string]any{"sessionId": id, "pid": s.Pid()})
}

func bridgeStopGame(sessionID string, force bool) string {
	mu.Lock()
	s := sessions[sessionID]
	mu.Unlock()
	if s == nil {
		return failMsg("core: unknown session %q", sessionID)
	}
	if force {
		if err := s.Kill(); err != nil {
			return fail(err)
		}
	} else {
		s.Stop(10 * time.Second)
	}
	return mustJSON(map[string]any{"sessionId": sessionID, "stopping": true})
}

func bridgeDetectJava(javaHome string) string {
	if javaHome == "" {
		return failMsg("core: javaHome is required")
	}
	info, err := javaruntime.Inspect(javaHome)
	if err != nil {
		return fail(err)
	}
	return mustJSON(info)
}

func bridgeSelectJava(reqJSON string) string {
	var req struct {
		RuntimesDir   string `json:"runtimesDir"`
		RequiredMajor int    `json:"requiredMajor"`
		Component     string `json:"component"`
		Arch          string `json:"arch"`
	}
	if err := json.Unmarshal([]byte(reqJSON), &req); err != nil {
		return fail(err)
	}
	if req.RuntimesDir == "" {
		return failMsg("core: runtimesDir is required")
	}
	store := &javaruntime.Store{Root: req.RuntimesDir}
	candidates, err := store.Scan()
	if err != nil {
		return fail(err)
	}
	info, err := javaruntime.Select(candidates, req.RequiredMajor, req.Component, req.Arch)
	if err != nil {
		return fail(err)
	}
	return mustJSON(info)
}

func bridgeExportBundle(reqJSON string) string {
	var req game.BundleRequest
	if err := json.Unmarshal([]byte(reqJSON), &req); err != nil {
		return fail(err)
	}
	res, err := core.ExportBundle(req)
	if err != nil {
		return fail(err)
	}
	return mustJSON(res)
}

func bridgeRunProcessors(reqJSON string) string {
	var req core.ProcessorRequest
	if err := json.Unmarshal([]byte(reqJSON), &req); err != nil {
		return fail(err)
	}
	ctx := context.Background()
	res, err := core.RunProcessors(ctx, req, func(ev installer.Event) {
		emit("installer_"+ev.Type, "", "", ev)
	})
	if err != nil {
		if res != nil {
			emit("installer_failed", "", "", map[string]any{"error": err.Error(), "result": res})
		}
		return fail(err)
	}
	return mustJSON(res)
}
