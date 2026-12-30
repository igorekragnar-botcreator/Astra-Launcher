package launch

import "strings"

// Expand replaces ${key} placeholders using lookup. Unknown placeholders are
// left untouched so a missing value is visible in the launch log instead of
// silently producing an empty argument.
func Expand(s string, lookup func(string) (string, bool)) string {
	if !strings.Contains(s, "${") {
		return s
	}
	var b strings.Builder
	b.Grow(len(s))
	for i := 0; i < len(s); {
		j := strings.Index(s[i:], "${")
		if j < 0 {
			b.WriteString(s[i:])
			break
		}
		b.WriteString(s[i : i+j])
		start := i + j
		end := strings.IndexByte(s[start:], '}')
		if end < 0 {
			b.WriteString(s[start:])
			break
		}
		key := s[start+2 : start+end]
		if v, ok := lookup(key); ok {
			b.WriteString(v)
		} else {
			b.WriteString(s[start : start+end+1])
		}
		i = start + end + 1
	}
	return b.String()
}

// ExpandMap is Expand with a plain map.
func ExpandMap(s string, vars map[string]string) string {
	return Expand(s, func(k string) (string, bool) {
		v, ok := vars[k]
		return v, ok
	})
}

func containsArg(args []string, want string) bool {
	for _, a := range args {
		if a == want {
			return true
		}
	}
	return false
}
