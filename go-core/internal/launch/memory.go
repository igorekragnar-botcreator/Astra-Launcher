package launch

import (
	"fmt"
	"strings"
)

// MemoryMode selects how the heap is sized.
type MemoryMode string

const (
	MemoryAuto   MemoryMode = "auto"
	MemoryManual MemoryMode = "manual"
)

// MemoryConfig is the launcher's memory setting. In auto mode MinMB/MaxMB are
// ignored and the heap is derived from DeviceRAMMB (total physical RAM).
type MemoryConfig struct {
	Mode        MemoryMode `json:"mode,omitempty"`
	MinMB       int        `json:"minMb,omitempty"`
	MaxMB       int        `json:"maxMb,omitempty"`
	DeviceRAMMB int        `json:"deviceRamMb,omitempty"`
}

// MemoryPlan is the resulting -Xms/-Xmx pair plus a human readable reason that
// the UI can show next to the auto setting.
type MemoryPlan struct {
	XmsMB  int    `json:"xmsMb"`
	XmxMB  int    `json:"xmxMb"`
	Mode   string `json:"mode"`
	Reason string `json:"reason"`
}

const (
	minHeapMB        = 256
	minAutoXmxMB     = 512
	maxAutoXmxMB     = 4096
	heapRoundingMB   = 64
	androidReserveMB = 1536 // Android, launcher process, renderer and JVM overhead
	autoHeapPercent  = 55   // share of the usable RAM handed to the Java heap
	maxManualHeapMB  = 65536
	minManualHeapMB  = 128
)

// AutoMemory derives Xms/Xmx from the device's total RAM. The goal is a stable
// default for phones: keep enough RAM for Android and the renderer, give the
// Java heap a bit more than half of the rest and cap it so GC pauses on mobile
// CPUs stay reasonable.
func AutoMemory(deviceRAMMB int) (xmsMB, xmxMB int, reason string) {
	if deviceRAMMB <= 0 {
		return 512, 1024, "device RAM unknown: conservative default 1024 MB heap"
	}
	reserve := androidReserveMB
	if deviceRAMMB <= 2048 {
		reserve = deviceRAMMB / 2
	}
	usable := deviceRAMMB - reserve
	if usable < minAutoXmxMB {
		usable = minAutoXmxMB
	}
	xmx := usable * autoHeapPercent / 100
	xmx = roundDown(xmx, heapRoundingMB)
	if xmx < minAutoXmxMB {
		xmx = minAutoXmxMB
	}
	if xmx > maxAutoXmxMB {
		xmx = maxAutoXmxMB
	}
	xms := roundDown(xmx/2, heapRoundingMB)
	if xms < minHeapMB {
		xms = minHeapMB
	}
	if xms > xmx {
		xms = xmx
	}
	reason = fmt.Sprintf("device %d MB - reserve %d MB = %d MB usable; %d%% -> %d MB (capped at %d MB)",
		deviceRAMMB, reserve, usable, autoHeapPercent, xmx, maxAutoXmxMB)
	return xms, xmx, reason
}

// PlanMemory turns a MemoryConfig into a validated heap plan.
func PlanMemory(cfg MemoryConfig) (MemoryPlan, error) {
	mode := MemoryMode(strings.ToLower(strings.TrimSpace(string(cfg.Mode))))
	if mode == "" {
		mode = MemoryAuto
	}
	switch mode {
	case MemoryAuto:
		xms, xmx, reason := AutoMemory(cfg.DeviceRAMMB)
		return MemoryPlan{XmsMB: xms, XmxMB: xmx, Mode: string(MemoryAuto), Reason: reason}, nil
	case MemoryManual:
		xms, xmx := cfg.MinMB, cfg.MaxMB
		if xmx <= 0 {
			return MemoryPlan{}, fmt.Errorf("launch: manual memory requires maxMb > 0")
		}
		if xmx < minManualHeapMB {
			xmx = minManualHeapMB
		}
		if xmx > maxManualHeapMB {
			return MemoryPlan{}, fmt.Errorf("launch: maxMb %d is unreasonably large", cfg.MaxMB)
		}
		if xms <= 0 {
			xms = xmx / 2
		}
		if xms > xmx {
			return MemoryPlan{}, fmt.Errorf("launch: minMb %d is greater than maxMb %d", cfg.MinMB, cfg.MaxMB)
		}
		if xms < minHeapMB {
			xms = minHeapMB
			if xms > xmx {
				xms = xmx
			}
		}
		return MemoryPlan{XmsMB: xms, XmxMB: xmx, Mode: string(MemoryManual), Reason: "manual"}, nil
	default:
		return MemoryPlan{}, fmt.Errorf("launch: unknown memory mode %q", cfg.Mode)
	}
}

func roundDown(v, step int) int {
	if step <= 0 {
		return v
	}
	return v / step * step
}
