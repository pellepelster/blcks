package client

import (
	"testing"
)

func TestDetailTextReadsWhatThePersonActsOn(t *testing.T) {
	cases := map[string]struct{ body, want string }{
		"a refusal":             {`{"errors":[{"code":"NAME_TAKEN","field":"name","message":"this name is taken"}]}`, "name: this name is taken"},
		"a refusal of the call": {`{"errors":[{"code":"REJECTED","field":"","message":"environment 'e' still has servers ('web-1')"}]}`, "environment 'e' still has servers ('web-1')"},
		"several refusals":      {`{"errors":[{"field":"name","message":"too short"},{"field":"port","message":"must be set"}]}`, "name: too short; port: must be set"},
		"another json answer":   {`{"timestamp":"now","status":500,"error":"Internal Server Error","path":"/api/v1/x"}`, "Internal Server Error"},
		"a message":             {`{"message":"the takeout has expired"}`, "the takeout has expired"},
		"text":                  {"the file is empty\n", "the file is empty"},
		"json it cannot read":   {`[1,2,3]`, ""},
		"nothing":               {"  ", ""},
	}
	for name, c := range cases {
		if got := DetailText([]byte(c.body)); got != c.want {
			t.Errorf("%s: want %q, got %q", name, c.want, got)
		}
	}
}
