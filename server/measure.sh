#!/bin/bash
set -eu
cg=/sys/fs/cgroup$(cut -d: -f3 /proc/self/cgroup)
test "$(<"$cg/memory.max")" = 1887436800
test "$(<"$cg/memory.swap.max")" = 0
test "$(<"$cg/cpu.max")" = "40000 20000"
export OMP_DYNAMIC=FALSE OMP_MAX_ACTIVE_LEVELS=1 OMP_NUM_THREADS=2 OMP_THREAD_LIMIT=2 MALLOC_ARENA_MAX=2 MALLOC_MMAP_THRESHOLD_=131072
/usr/bin/time -v ./release/stream model.bin input.wav out
peak=$(<"$cg/memory.peak")
echo "group_peak_bytes=$peak" | tee peak.txt
cat "$cg/memory.events"
test "$peak" -lt $((1650*1024*1024))
