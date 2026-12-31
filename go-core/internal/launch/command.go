package launch

import (
	"errors"
	"fmt"
	"path/filepath"
	"strconv"
	"strings"

	"github.com/igorekragnar-botcreator/Astra-Launcher/go-core/internal/manifest"
)

// Account is the player identity passed to the game. Offline accounts use
// UserType "legacy" with an empty AccessToken.
type Account struct {
	Username    string `json:"username"`
	UUID        string `json:"uuid,omitempty"`
	AccessToken string `json:"accessToken,omitempty"`
	UserType    string `json:"userType,omitempty"`
	XUID        string `json:"xuid,omitempty"`
	ClientID    string `json:"clientId,omitempty"`
}

// Options describes everything needed to build the java command line.
type Options struct {
	Version         *manifest.Resolved
	VersionID       string // ${version_name}; defaults to Version.ID
	GameDir         string // working directory of the game process
	AssetsDir       string
	LibrariesDir    string
	NativesDir      string
	ClientJar       string // path to the vanilla client jar
	JavaPath        string
	Account         Account
	Memory          MemoryConfig
	GCProfile       GCProfile
	Width, Height   int
	Demo            bool
	LauncherName    string
	LauncherVersion string
	ExtraJVMArgs    []string
	ExtraGameArgs   []string
	Features        map[string]bool
	OS              string // "linux" on Android
	Arch            string // "arm64" on Android
	// LegacyAssetsDir overrides ${game_assets} for pre-1.7.3 versions whose
	// asset index is "virtual" (assets/virtual). Empty keeps AssetsDir.
	LegacyAssetsDir string
}

// Command is the fully resolved java invocation.
type Command struct {
	JavaPath     string     `json:"javaPath"`
	Args         []string   `json:"args"`         // JVM args, main class, game args
	RedactedArgs []string   `json:"redactedArgs"` // same as Args with the access token masked
	MainClass    string     `json:"mainClass"`
	Classpath    []string   `json:"classpath"`
	WorkDir      string     `json:"workDir"`
	Memory       MemoryPlan `json:"memory"`
	GCProfile    string     `json:"gcProfile"`
	VersionID    string     `json:"versionId"`
}

// Argv returns java plus all arguments.
func (c *Command) Argv() []string {
	argv := make([]string, 0, len(c.Args)+1)
	argv = append(argv, c.JavaPath)
	argv = append(argv, c.Args...)
	return argv
}

// Build assembles -Xms/-Xmx, G1GC flags, the manifest's conditional JVM
// arguments, the classpath, the main class and the game arguments.
func Build(opts Options) (*Command, error) {
	v := opts.Version
	if v == nil {
		return nil, errors.New("launch: nil version")
	}
	if opts.JavaPath == "" {
		return nil, errors.New("launch: java path is empty")
	}
	if opts.Account.Username == "" {
		return nil, errors.New("launch: account username is empty")
	}
	if opts.GameDir == "" || opts.LibrariesDir == "" || opts.NativesDir == "" {
		return nil, errors.New("launch: game, libraries and natives directories are required")
	}
	if opts.ClientJar == "" {
		return nil, errors.New("launch: client jar path is required")
	}
	if v.MainClass == "" {
		return nil, errors.New("launch: version has no mainClass")
	}

	osName := opts.OS
	if osName == "" {
		osName = "linux"
	}
	arch := opts.Arch
	if arch == "" {
		arch = "arm64"
	}
	versionID := opts.VersionID
	if versionID == "" {
		versionID = v.ID
	}
	sep := ":"
	if manifest.NormalizeOS(osName) == "windows" {
		sep = ";"
	}

	features := make(map[string]bool, len(opts.Features)+2)
	for k, val := range opts.Features {
		features[k] = val
	}
	features["is_demo_user"] = opts.Demo
	features["has_custom_resolution"] = opts.Width > 0 && opts.Height > 0
	env := manifest.Env{OS: osName, Arch: arch, Features: features}

	memPlan, err := PlanMemory(opts.Memory)
	if err != nil {
		return nil, err
	}

	// Classpath: allowed libraries' main artifacts, then the client jar.
	classpath := make([]string, 0, len(v.Libraries)+1)
	seenCP := make(map[string]bool, len(v.Libraries)+1)
	for _, lib := range v.Libraries {
		if !lib.Allowed(env) {
			continue
		}
		art, err := lib.Artifact()
		if err != nil {
			return nil, fmt.Errorf("launch: library %q: %w", lib.Name, err)
		}
		if art.Path == "" {
			return nil, fmt.Errorf("launch: library %q resolved to an empty path", lib.Name)
		}
		p := filepath.Join(opts.LibrariesDir, filepath.FromSlash(art.Path))
		if seenCP[p] {
			continue
		}
		seenCP[p] = true
		classpath = append(classpath, p)
	}
	if !seenCP[opts.ClientJar] {
		classpath = append(classpath, opts.ClientJar)
	}

	vars := map[string]string{
		"natives_directory":   opts.NativesDir,
		"launcher_name":       opts.LauncherName,
		"launcher_version":    opts.LauncherVersion,
		"classpath":           strings.Join(classpath, sep),
		"classpath_separator": sep,
		"library_directory":   opts.LibrariesDir,
		"version_name":        versionID,
	}

	jvm := make([]string, 0, 48+len(v.JVMArgs))
	jvm = append(jvm, fmt.Sprintf("-Xms%dM", memPlan.XmsMB), fmt.Sprintf("-Xmx%dM", memPlan.XmxMB))
	jvm = append(jvm, GCArgs(opts.GCProfile)...)

	hasLibraryPath := false
	for _, arg := range v.JVMArgs {
		if !manifest.Evaluate(arg.Rules, env) {
			continue
		}
		for _, raw := range arg.Values {
			val := ExpandMap(raw, vars)
			if strings.HasPrefix(val, "-Djava.library.path=") {
				hasLibraryPath = true
			}
			jvm = append(jvm, val)
		}
	}
	if !hasLibraryPath {
		jvm = append(jvm, "-Djava.library.path="+opts.NativesDir)
	}
	// Log4j configuration shipped with the version: the manifest argument is
	// "-Dlog4j.configurationFile=${path}" and ${path} points at the downloaded
	// assets/log_configs/<file.id>.
	if v.Logging != nil && v.Logging.Client != nil && v.Logging.Client.Argument != "" {
		logVars := map[string]string{"path": filepath.Join(opts.AssetsDir, "log_configs", v.Logging.Client.File.ID)}
		if arg := ExpandMap(v.Logging.Client.Argument, logVars); arg != "" && !containsArg(jvm, arg) {
			jvm = append(jvm, arg)
		}
	}
	if !hasClasspathFlag(jvm) {
		jvm = append(jvm, "-cp", strings.Join(classpath, sep))
	}
	jvm = append(jvm, opts.ExtraJVMArgs...)

	// Game arguments.
	userType := opts.Account.UserType
	if userType == "" {
		userType = "msa"
	}
	undashedUUID := strings.ReplaceAll(strings.ToLower(opts.Account.UUID), "-", "")
	assetsIndexName := v.Assets
	if v.AssetIndex != nil && v.AssetIndex.ID != "" {
		assetsIndexName = v.AssetIndex.ID
	}
	gameAssetsDir := opts.AssetsDir
	if opts.LegacyAssetsDir != "" {
		gameAssetsDir = opts.LegacyAssetsDir
	}
	gameVars := map[string]string{
		"auth_player_name":    opts.Account.Username,
		"auth_session":        "token:" + opts.Account.AccessToken + ":" + undashedUUID,
		"auth_access_token":   opts.Account.AccessToken,
		"auth_uuid":           undashedUUID,
		"auth_xuid":           opts.Account.XUID,
		"user_type":           userType,
		"clientid":            opts.Account.ClientID,
		"version_name":        versionID,
		"version_type":        v.Type,
		"game_directory":      opts.GameDir,
		"assets_root":         opts.AssetsDir,
		"assets_index_name":   assetsIndexName,
		"game_assets":         gameAssetsDir,
		"user_properties":     "{}",
		"resolution_width":    strconv.Itoa(opts.Width),
		"resolution_height":   strconv.Itoa(opts.Height),
		"launcher_name":       opts.LauncherName,
		"launcher_version":    opts.LauncherVersion,
		"library_directory":   opts.LibrariesDir,
		"classpath_separator": sep,
	}

	game := make([]string, 0, 32+len(v.GameArgs))
	if len(v.GameArgs) > 0 {
		for _, arg := range v.GameArgs {
			if !manifest.Evaluate(arg.Rules, env) {
				continue
			}
			for _, raw := range arg.Values {
				game = append(game, ExpandMap(raw, gameVars))
			}
		}
	} else if v.LegacyArgs != "" {
		// Pre-1.13 versions (and old Forge) describe game args as one string.
		for _, tok := range strings.Fields(v.LegacyArgs) {
			game = append(game, ExpandMap(tok, gameVars))
		}
		if opts.Width > 0 && opts.Height > 0 && !containsArg(game, "--width") {
			game = append(game, "--width", strconv.Itoa(opts.Width), "--height", strconv.Itoa(opts.Height))
		}
		if opts.Demo && !containsArg(game, "--demo") {
			game = append(game, "--demo")
		}
	}
	game = append(game, opts.ExtraGameArgs...)

	args := make([]string, 0, len(jvm)+1+len(game))
	args = append(args, jvm...)
	args = append(args, v.MainClass)
	args = append(args, game...)

	return &Command{
		JavaPath:     opts.JavaPath,
		Args:         args,
		RedactedArgs: redact(args, opts.Account.AccessToken),
		MainClass:    v.MainClass,
		Classpath:    classpath,
		WorkDir:      opts.GameDir,
		Memory:       memPlan,
		GCProfile:    string(NormalizeGCProfile(string(opts.GCProfile))),
		VersionID:    versionID,
	}, nil
}

func hasClasspathFlag(args []string) bool {
	for _, a := range args {
		if a == "-cp" || a == "-classpath" || a == "--class-path" {
			return true
		}
	}
	return false
}

func redact(args []string, token string) []string {
	out := make([]string, len(args))
	copy(out, args)
	if token == "" {
		return out
	}
	for i, a := range out {
		if strings.Contains(a, token) {
			out[i] = strings.ReplaceAll(a, token, "***")
		}
	}
	return out
}
