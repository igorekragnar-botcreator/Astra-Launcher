package launch

import "strings"

// GCProfile selects the G1GC tuning preset.
type GCProfile string

const (
	// GCBalanced is Aikar's flag set adapted for phones: it keeps pause times
	// low without paying the startup cost of AlwaysPreTouch.
	GCBalanced GCProfile = "balanced"
	// GCAggressive adds AlwaysPreTouch and a larger region size for devices
	// with plenty of RAM where smooth frame times matter more than startup time.
	GCAggressive GCProfile = "aggressive"
	// GCLowLatency trades throughput for shorter pauses (smaller young gen).
	GCLowLatency GCProfile = "low_latency"
	// GCMinimal is for low-end devices: plain G1GC with a pause goal only.
	GCMinimal GCProfile = "minimal"
)

// NormalizeGCProfile maps user input to a known profile, defaulting to balanced.
func NormalizeGCProfile(s string) GCProfile {
	switch strings.ToLower(strings.TrimSpace(s)) {
	case "aggressive":
		return GCAggressive
	case "low_latency", "low-latency", "lowlatency", "latency":
		return GCLowLatency
	case "minimal", "low", "off":
		return GCMinimal
	default:
		return GCBalanced
	}
}

// GCArgs returns the JVM flags for a profile. The heap size flags (-Xms/-Xmx)
// are produced by PlanMemory and are not part of this list.
func GCArgs(profile GCProfile) []string {
	switch NormalizeGCProfile(string(profile)) {
	case GCAggressive:
		return []string{
			"-XX:+UnlockExperimentalVMOptions",
			"-XX:+UseG1GC",
			"-XX:+ParallelRefProcEnabled",
			"-XX:MaxGCPauseMillis=200",
			"-XX:+DisableExplicitGC",
			"-XX:+AlwaysPreTouch",
			"-XX:G1NewSizePercent=30",
			"-XX:G1MaxNewSizePercent=40",
			"-XX:G1HeapRegionSize=16M",
			"-XX:G1ReservePercent=20",
			"-XX:G1HeapWastePercent=5",
			"-XX:G1MixedGCCountTarget=4",
			"-XX:InitiatingHeapOccupancyPercent=15",
			"-XX:G1MixedGCLiveThresholdPercent=90",
			"-XX:G1RSetUpdatingPauseTimePercent=5",
			"-XX:SurvivorRatio=32",
			"-XX:+PerfDisableSharedMem",
			"-XX:MaxTenuringThreshold=1",
		}
	case GCLowLatency:
		return []string{
			"-XX:+UnlockExperimentalVMOptions",
			"-XX:+UseG1GC",
			"-XX:+ParallelRefProcEnabled",
			"-XX:MaxGCPauseMillis=50",
			"-XX:+DisableExplicitGC",
			"-XX:G1NewSizePercent=20",
			"-XX:G1MaxNewSizePercent=30",
			"-XX:G1HeapRegionSize=4M",
			"-XX:G1ReservePercent=15",
			"-XX:InitiatingHeapOccupancyPercent=20",
			"-XX:+PerfDisableSharedMem",
		}
	case GCMinimal:
		return []string{
			"-XX:+UseG1GC",
			"-XX:MaxGCPauseMillis=200",
			"-XX:+DisableExplicitGC",
			"-XX:+PerfDisableSharedMem",
		}
	default:
		return []string{
			"-XX:+UnlockExperimentalVMOptions",
			"-XX:+UseG1GC",
			"-XX:+ParallelRefProcEnabled",
			"-XX:MaxGCPauseMillis=200",
			"-XX:+DisableExplicitGC",
			"-XX:G1NewSizePercent=30",
			"-XX:G1MaxNewSizePercent=40",
			"-XX:G1HeapRegionSize=8M",
			"-XX:G1ReservePercent=20",
			"-XX:G1HeapWastePercent=5",
			"-XX:G1MixedGCCountTarget=4",
			"-XX:InitiatingHeapOccupancyPercent=15",
			"-XX:G1MixedGCLiveThresholdPercent=90",
			"-XX:G1RSetUpdatingPauseTimePercent=5",
			"-XX:SurvivorRatio=32",
			"-XX:+PerfDisableSharedMem",
			"-XX:MaxTenuringThreshold=1",
		}
	}
}
