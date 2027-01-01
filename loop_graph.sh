#!/data/data/com.termux/files/usr/bin/bash
# Open Web Graph + Loop driver.
# - Reads current_node from GRAPH_STATE.json via python3 every loop.
# - Exits on DONE, blocked=true, or an unresolved max-iteration block.
# - Runs graph-orchestrator in a FRESH context each loop (no --continue/--session).
# - Uses only verified `opencode run` flags: --agent, --auto, --title.
# - Logs to $HOME/opencode-graph.log and sleeps 20s before retrying on ECONNRESET or non-zero exit.

set -u

SCRIPT_DIR="$(cd "$(dirname "${BASH_SOURCE[0]}")" && pwd)"
REPO_DIR="${OPENWEB_REPO_DIR:-$SCRIPT_DIR}"
LOG="${OPENCODE_GRAPH_LOG:-$HOME/opencode-graph.log}"
STATE_FILE="$REPO_DIR/GRAPH_STATE.json"
MAX_LOOPS=15
RETRY_SLEEP=20
AGENT="graph-orchestrator"

log() {
  printf '[%s] %s\n' "$(date -u +%Y-%m-%dT%H:%M:%SZ)" "$*" >> "$LOG"
}

state_status() {
  python3 - "$STATE_FILE" <<'PY'
import json
import sys

path = sys.argv[1]
try:
    with open(path, "r", encoding="utf-8") as fh:
        state = json.load(fh)
except Exception as exc:  # corrupt/missing state must not hang silently
    print(f"ERROR|{exc}")
    raise SystemExit(0)

node = str(state.get("current_node") or "UNKNOWN")
if node == "DONE":
    print("DONE|DONE")
    raise SystemExit(0)

if bool(state.get("blocked")):
    reason = state.get("block_reason") or "blocked=true in GRAPH_STATE.json"
    print(f"BLOCKED|{reason}")
    raise SystemExit(0)

try:
    max_iter = int(state.get("max_iterations_per_node") or 3)
except Exception:
    max_iter = 3

iters = state.get("node_iterations") or {}
gates = state.get("gate_status") or {}
try:
    used = int(iters.get(node) or 0)
except Exception:
    used = 0
gate = str(gates.get(node) or "unknown")

# node_iterations counts started attempts. If a node has consumed all allowed
# attempts and its gate is not 'pass', treat it as an unresolved max-iteration block.
if used >= max_iter and gate != "pass":
    print(f"BLOCKED|max iterations reached for {node} ({used}/{max_iter}, gate={gate}) without gate pass")
    raise SystemExit(0)

print(f"RUN|{node}")
PY
}

# Diagnostic helper: print the interpreted state without invoking opencode.
if [ "${1:-}" = "--status" ]; then
  state_status
  exit 0
fi

mkdir -p "$(dirname "$LOG")" 2>/dev/null || true
cd "$REPO_DIR" || { echo "Cannot cd to $REPO_DIR" >&2; exit 1; }

if ! command -v opencode >/dev/null 2>&1; then
  log "ERROR: opencode CLI not found in PATH; aborting."
  exit 1
fi

log "=== Open Web graph loop starting (repo=$REPO_DIR, max_loops=$MAX_LOOPS, agent=$AGENT) ==="

for ((loop=1; loop<=MAX_LOOPS; loop++)); do
  status_line="$(state_status)"
  IFS='|' read -r kind detail <<< "$status_line"

  case "$kind" in
    DONE)
      log "Graph reached DONE; exiting cleanly."
      exit 0
      ;;
    BLOCKED)
      log "Graph blocked (unresolved): $detail"
      exit 2
      ;;
    ERROR)
      log "State read error: $detail; sleeping ${RETRY_SLEEP}s before retry."
      sleep "$RETRY_SLEEP"
      continue
      ;;
    RUN)
      node="$detail"
      ;;
    *)
      log "Unexpected state status '$status_line'; sleeping ${RETRY_SLEEP}s before retry."
      sleep "$RETRY_SLEEP"
      continue
      ;;
  esac

  log "=== Loop $loop/$MAX_LOOPS: current_node=$node (fresh graph-orchestrator context) ==="
  PROMPT="You are graph-orchestrator for Open Web. Work in $REPO_DIR on branch v0.3-dev. Read AGENTS.md, GRAPH_STATE.json, and the last 80 lines of SQUAD_CHAT.md before acting. Execute ONLY the current node ($node) for this turn: follow its workflow, gate rules, ownership boundaries, iteration guard and commit rules exactly. Log every handoff/critique/verdict to SQUAD_CHAT.md in the required format, update GRAPH_STATE.json atomically, and commit progress to v0.3-dev. Stop when this node's gate is decided or the graph is blocked."

  run_tmp_dir="${TMPDIR:-${PREFIX:-/data/data/com.termux/files/usr}/tmp}"
  run_out="$(mktemp "$run_tmp_dir/openweb-graph-run.XXXXXX" 2>/dev/null || mktemp)"
  start_epoch="$(date +%s)"
  opencode run --agent "$AGENT" --auto --title "Open Web graph loop $loop - $node" "$PROMPT" >"$run_out" 2>&1
  rc=$?
  elapsed=$(( $(date +%s) - start_epoch ))
  cat "$run_out" >> "$LOG"

  reset_hit=0
  if grep -qi "ECONNRESET" "$run_out" 2>/dev/null; then
    reset_hit=1
  fi
  rm -f "$run_out"

  if [ "$rc" -ne 0 ] || [ "$reset_hit" -eq 1 ]; then
    log "Loop $loop/$MAX_LOOPS failed (node=$node, exit=$rc, ECONNRESET=$reset_hit, ${elapsed}s). Sleeping ${RETRY_SLEEP}s before retrying in a fresh context."
    sleep "$RETRY_SLEEP"
    continue
  fi

  log "=== Loop $loop/$MAX_LOOPS finished node=$node (exit=0, ${elapsed}s) ==="
done

log "MAX_LOOPS ($MAX_LOOPS) exhausted without reaching DONE; stopping."
exit 3
