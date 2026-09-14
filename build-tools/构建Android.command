#!/bin/zsh

emulate -L zsh
set -euo pipefail

"${0:A:h}/android-build.sh"
