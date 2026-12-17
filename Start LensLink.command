#!/bin/zsh
cd "${0:A:h}"
export PATH="$HOME/.local/bin:/opt/homebrew/bin:/usr/local/bin:$PATH"
runtime=runtime/arm64/node
[[ "$(uname -m)" == x86_64 ]] && runtime=runtime/x64/node
if [[ -x "$runtime" ]]; then
  exec "$runtime" mac/server.mjs --open
elif (( $+commands[node] )); then
  exec node mac/server.mjs --open
else
  print "Download the complete Mac ZIP at https://github.com/surragence/lenslink/releases/latest or install Node.js 22."
  exit 1
fi
