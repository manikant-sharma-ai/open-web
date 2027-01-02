#!/data/data/com.termux/files/usr/bin/bash
# Open Web Graph + Loop driver.
# - Reads current_node from GRAPH_STATE.json via python3 every loop.
# - Exits on DONE, blocked=true, or an unresolved max-iteration block.
# - Runs graph-orchestrator in a FRESH context each loop (no --continue/--session).
# - Uses only verified `opencode run` flags: --agent, --auto, --title.
# - Logs to $HOME/opencode-graph.log and sleeps 20s before retrying on ECONNRESET or non-zero exit.
# - Guardrails: scope/diff check against loop_guardrails in GRAPH_STATE.json, optional build gate
#   with rollback on failure, and atomic GRAPH_STATE.json writes (temp file + os.replace).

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

append_bus_guardrail() {
  local node="$1" status="$2" evidence="$3"
  printf '[%s | %s | graph-orchestrator -> GATE | %s]: %s\n' \
    "$(date -u +%Y-%m-%dT%H:%M:%SZ)" "$node" "$status" "$evidence" >> "$REPO_DIR/SQUAD_CHAT.md"
}

state_update_atomic() {
  local action="$1" value="$2"
  python3 - "$STATE_FILE" "$action" "$value" <<'PY'
import json
import os
import sys
import tempfile

path, action, value = sys.argv[1], sys.argv[2], sys.argv[3]
with open(path, "r", encoding="utf-8") as fh:
    state = json.load(fh)

if action == "block":
    state["blocked"] = True
    state["block_reason"] = value
    node = state.get("current_node")
    gates = state.get("gate_status")
    if isinstance(gates, dict) and node in gates:
        gates[node] = "blocked"
else:
    raise SystemExit(f"unknown state action: {action}")

directory = os.path.dirname(os.path.abspath(path)) or "."
mode = os.stat(path).st_mode
fd, tmp_path = tempfile.mkstemp(prefix=".GRAPH_STATE.", suffix=".tmp", dir=directory)
try:
    with os.fdopen(fd, "w", encoding="utf-8") as fh:
        json.dump(state, fh, indent=2, ensure_ascii=False)
        fh.write("\n")
        fh.flush()
        os.fsync(fh.fileno())
    os.chmod(tmp_path, mode)
    os.replace(tmp_path, path)
except BaseException:
    try:
        os.unlink(tmp_path)
    except OSError:
        pass
    raise
PY
}

guardrail_block() {
  local node="$1" reason="$2"
  log "GUARDRAIL BLOCKED node=$node reason=$reason"
  if state_update_atomic block "$reason"; then
    append_bus_guardrail "$node" "BLOCKED" "loop guardrail: $reason"
  else
    log "ERROR: failed to atomically update GRAPH_STATE.json for guardrail block"
  fi
}

scope_diff_check() {
  local pre_head="$1"
  python3 - "$STATE_FILE" "$REPO_DIR" "$pre_head" <<'PY'
import json
import subprocess
import sys

state_path, repo, pre_head = sys.argv[1], sys.argv[2], sys.argv[3]
with open(state_path, "r", encoding="utf-8") as fh:
    state = json.load(fh)
cfg = state.get("loop_guardrails") or {}
allowed = cfg.get("allowed_paths") or []
protected = cfg.get("protected_paths") or []


def git(*args):
    proc = subprocess.run(["git", "-C", repo, *args], capture_output=True, text=True)
    if proc.returncode != 0:
        return ""
    return proc.stdout


paths = set()
if pre_head and pre_head != "HEAD":
    paths.update(p for p in git("diff", "--name-only", f"{pre_head}..HEAD").splitlines() if p)
paths.update(p for p in git("diff", "--name-only", "HEAD").splitlines() if p)
paths.update(p for p in git("ls-files", "--others", "--exclude-standard").splitlines() if p)


def matches(path, entries):
    for entry in entries:
        if entry.endswith("/"):
            if path.startswith(entry):
                return True
        elif path == entry:
            return True
    return False


if not allowed:
    print("SCOPE_CHECK_ERROR loop_guardrails.allowed_paths missing or empty")
    raise SystemExit(2)

violations = []
for path in sorted(paths):
    if matches(path, protected) or not matches(path, allowed):
        violations.append(path)

if violations:
    print("SCOPE_CHECK_VIOLATION " + ", ".join(violations))
    raise SystemExit(1)

if paths:
    print(f"SCOPE_CHECK_OK {len(paths)} changed path(s): " + ", ".join(sorted(paths)))
else:
    print("SCOPE_CHECK_OK 0 changed path(s)")
PY
}

log_diff_stat() {
  local pre_head="$1"
  log "--- git diff --stat (${pre_head:0:8}..HEAD) ---"
  git -C "$REPO_DIR" diff --stat "${pre_head}..HEAD" >> "$LOG" 2>&1 || true
  if [ -n "$(git -C "$REPO_DIR" status --porcelain=v1)" ]; then
    log "--- git diff --stat (working tree) ---"
    git -C "$REPO_DIR" diff --stat >> "$LOG" 2>&1 || true
    git -C "$REPO_DIR" status --short >> "$LOG" 2>&1 || true
  fi
}

rollback_turn_changes() {
  local pre_head="$1" node="$2"
  local cur_head
  cur_head="$(git -C "$REPO_DIR" rev-parse HEAD)"
  if [ "$cur_head" != "$pre_head" ]; then
    if git -C "$REPO_DIR" revert --no-commit "${pre_head}..${cur_head}" >> "$LOG" 2>&1; then
      if git -C "$REPO_DIR" commit -m "rollback(guardrail): revert failed build turn for $node" >> "$LOG" 2>&1; then
        log "ROLLBACK reverted commits ${pre_head:0:8}..${cur_head:0:8} (safe revert commit, no force-push)"
      else
        log "ROLLBACK reverted commits in index but commit failed; manual recovery needed"
        return 1
      fi
    else
      git -C "$REPO_DIR" revert --abort >> "$LOG" 2>&1 || true
      log "ROLLBACK FAILED to revert commits ${pre_head:0:8}..${cur_head:0:8}; manual recovery needed"
      return 1
    fi
  fi
  if [ "${STEP_START_CLEAN:-0}" = "1" ]; then
    git -C "$REPO_DIR" checkout -- . >> "$LOG" 2>&1 || true
    git -C "$REPO_DIR" clean -fd >> "$LOG" 2>&1 || true
    log "ROLLBACK restored tracked files and removed untracked files (tree was clean at turn start)"
  elif [ -n "$(git -C "$REPO_DIR" status --porcelain=v1)" ]; then
    log "ROLLBACK note: pre-existing dirty files preserved; only committed turn changes reverted"
  fi
  return 0
}

build_gate_check() {
  local pre_head="$1" node="$2" loop_no="$3"
  local cfg enabled skip_sdk cmd timeout_sec rollback
  cfg="$(python3 - "$STATE_FILE" <<'PY'
import json
import sys

with open(sys.argv[1], "r", encoding="utf-8") as fh:
    cfg = json.load(fh).get("loop_guardrails") or {}
print("\t".join([
    str(bool(cfg.get("build_check_enabled", True))),
    str(bool(cfg.get("skip_build_if_sdk_missing", True))),
    str(cfg.get("build_check_command") or "./gradlew assembleDebug --no-daemon --console=plain"),
    str(int(cfg.get("build_check_timeout_seconds") or 1200)),
    str(bool(cfg.get("rollback_on_build_fail", True))),
]))
PY
)" || { log "GUARDRAIL ERROR: cannot read build_check config from $STATE_FILE"; return 1; }
  IFS=$'\t' read -r enabled skip_sdk cmd timeout_sec rollback <<< "$cfg"

  if [ "$enabled" != "True" ] || [ "${OPENWEB_BUILD_CHECK:-1}" = "0" ]; then
    log "Build gate skipped (disabled by GRAPH_STATE.json or OPENWEB_BUILD_CHECK=0)"
    return 0
  fi
  if [ "$skip_sdk" = "True" ]; then
    local sdk_root="${ANDROID_HOME:-${ANDROID_SDK_ROOT:-$HOME/android-sdk}}"
    if [ -z "$(ls -A "$sdk_root/platforms" 2>/dev/null)" ]; then
      log "Build gate skipped: Android SDK platforms missing under $sdk_root (known Step 1 environment blocker)"
      return 0
    fi
  fi

  local build_log rc rb
  build_log="$(mktemp "${run_tmp_dir:-${TMPDIR:-$HOME}}/openweb-build.XXXXXX" 2>/dev/null || mktemp)"
  log "Build gate running: $cmd (timeout ${timeout_sec}s) node=$node loop=$loop_no"
  ( cd "$REPO_DIR" && timeout "$timeout_sec" bash -c "$cmd" ) > "$build_log" 2>&1
  rc=$?
  if [ "$rc" -eq 0 ]; then
    rm -f "$build_log"
    log "Build gate PASSED node=$node loop=$loop_no"
    return 0
  fi

  log "Build gate FAILED (exit=$rc) node=$node loop=$loop_no; last 30 lines:"
  tail -n 30 "$build_log" >> "$LOG" 2>/dev/null || true
  rm -f "$build_log"
  rb="skipped"
  if [ "$rollback" = "True" ]; then
    if rollback_turn_changes "$pre_head" "$node"; then rb="ok"; else rb="failed"; fi
  fi
  guardrail_block "$node" "build gate failed (exit=$rc) on loop $loop_no; rollback=$rb; see $LOG"
  return 1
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
  pre_head="$(git -C "$REPO_DIR" rev-parse HEAD)"
  if [ -n "$(git -C "$REPO_DIR" status --porcelain=v1)" ]; then
    STEP_START_CLEAN=0
  else
    STEP_START_CLEAN=1
  fi
  if ! scope_out="$(scope_diff_check "$pre_head" 2>&1)"; then
    log "Scope/diff check FAILED before attempt: $scope_out"
    guardrail_block "$node" "scope/diff check failed before attempt: $scope_out"
    exit 2
  fi
  log "Scope/diff check before attempt: $scope_out"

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

  log_diff_stat "$pre_head"
  if ! scope_out="$(scope_diff_check "$pre_head" 2>&1)"; then
    log "Scope/diff check FAILED after attempt: $scope_out"
    guardrail_block "$node" "scope/diff check failed after attempt: $scope_out"
    exit 2
  fi
  log "Scope/diff check after attempt: $scope_out"
  if ! build_gate_check "$pre_head" "$node" "$loop"; then
    log "Loop guardrail build gate blocked graph; exiting."
    exit 2
  fi

  log "=== Loop $loop/$MAX_LOOPS finished node=$node (exit=0, ${elapsed}s) ==="
done

log "MAX_LOOPS ($MAX_LOOPS) exhausted without reaching DONE; stopping."
exit 3
