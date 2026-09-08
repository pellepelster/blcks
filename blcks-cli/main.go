package main

import (
	"os"

	"github.com/pellepelster/blcks/blcks-cli/internal/cli"
)

func main() {
	os.Exit(cli.Execute())
}
