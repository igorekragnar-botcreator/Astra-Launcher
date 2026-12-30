//go:build !android || !cgo

// Package main is a stub for desktop builds: the real JNI bridge lives in
// export.go / bridge.go and is only compiled for GOOS=android with cgo.
package main

func main() {}
