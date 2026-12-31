package core

import "github.com/igorekragnar-botcreator/Astra-Launcher/go-core/internal/game"

// ExportBundle packages logs, crash reports and optional diagnosis into one
// credential-redacted ZIP archive.
func ExportBundle(req game.BundleRequest) (*game.BundleResult, error) {
	return game.WriteBundle(req)
}
