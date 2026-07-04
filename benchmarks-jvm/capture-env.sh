#!/usr/bin/env bash
#
# Captures the machine + JDK identity that a benchmark number is meaningless
# without: JDK vendor/version/VM, OS, CPU model and core counts, RAM, and — the
# most-overlooked one — whether CPU frequency scaling / turbo was pinned. JMH
# already embeds the JDK/VM per record in its JSON, but never the OS or CPU, so
# this is the missing half of a reproducible result.
#
# Portable across macOS (dev) and Linux (CI). Non-destructive; safe to run
# unattended. Writes `key=value` lines to stdout (redirect into the results dir).
#
# Usage: ./capture-env.sh > results/<label>/environment.txt
set -euo pipefail

emit() { printf '%s=%s\n' "$1" "$2"; }

emit "captured_at" "$(date -u '+%Y-%m-%dT%H:%M:%SZ')"

# --- JDK ---------------------------------------------------------------------
if command -v java >/dev/null 2>&1; then
    # `java -version` prints to stderr; first line is the version, second the VM.
    java_version_raw="$(java -version 2>&1 | tr '\n' '|')"
    emit "java_version" "${java_version_raw%|}"
    emit "java_home" "${JAVA_HOME:-<unset>}"
else
    emit "java_version" "<java not on PATH>"
fi

# --- OS + CPU (branch on uname) ---------------------------------------------
os="$(uname -s)"
emit "os_kernel" "$(uname -srm)"

case "$os" in
    Darwin)
        emit "os_product" "$(sw_vers -productName 2>/dev/null || echo macOS) $(sw_vers -productVersion 2>/dev/null) ($(sw_vers -buildVersion 2>/dev/null))"
        # brand_string can be empty on some early Apple Silicon; fall back to hw.model.
        cpu="$(sysctl -n machdep.cpu.brand_string 2>/dev/null || true)"
        [ -z "$cpu" ] && cpu="$(sysctl -n hw.model 2>/dev/null || echo unknown)"
        emit "cpu_model" "$cpu"
        emit "cpu_physical_cores" "$(sysctl -n hw.physicalcpu 2>/dev/null || echo '?')"
        emit "cpu_logical_cores" "$(sysctl -n hw.logicalcpu 2>/dev/null || echo '?')"
        emit "ram_bytes" "$(sysctl -n hw.memsize 2>/dev/null || echo '?')"
        # Apple Silicon exposes no fixed frequency and schedules opaque P/E cores.
        emit "freq_pinned" "no (Apple Silicon: turbo/P-E scheduling not controllable)"
        ;;
    Linux)
        if [ -r /etc/os-release ]; then
            emit "os_product" "$(. /etc/os-release; echo "$PRETTY_NAME")"
        else
            emit "os_product" "Linux (no /etc/os-release)"
        fi
        # `lscpu`/`sed` exit 0 even with no "Model name:" line, so an empty result
        # would silently pass a naive `||`; check emptiness explicitly and fall back.
        cpu="$(lscpu 2>/dev/null | sed -n 's/^Model name:[[:space:]]*//p' | head -1)"
        [ -z "$cpu" ] && cpu="$(grep -m1 'model name' /proc/cpuinfo 2>/dev/null | cut -d: -f2- | sed 's/^ //')"
        [ -z "$cpu" ] && cpu="unknown"
        emit "cpu_model" "$cpu"
        emit "cpu_logical_cores" "$(nproc 2>/dev/null || echo '?')"
        emit "ram_bytes" "$(awk '/MemTotal/ {print $2*1024; exit}' /proc/meminfo 2>/dev/null || echo '?')"
        gov="$(cat /sys/devices/system/cpu/cpu0/cpufreq/scaling_governor 2>/dev/null || echo unknown)"
        turbo="$(cat /sys/devices/system/cpu/intel_pstate/no_turbo 2>/dev/null || echo '?')"
        emit "cpu_governor" "$gov"
        emit "freq_pinned" "governor=$gov intel_pstate.no_turbo=$turbo (1 = turbo off)"
        ;;
    *)
        emit "os_product" "$os (unrecognized — CPU/RAM not captured)"
        ;;
esac
