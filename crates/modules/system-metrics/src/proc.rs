//! What the kernel tells about the memory and the CPU.

// These are no files on a disk, and no data of the node (DATA-3).
#![allow(clippy::disallowed_methods)]

use std::fs;
use std::io;

pub struct Memory {
    pub used: u64,
    pub total: u64,
}

pub fn memory() -> io::Result<Memory> {
    parse_memory(&fs::read_to_string("/proc/meminfo")?)
        .ok_or_else(|| io::Error::other("unexpected content of /proc/meminfo"))
}

fn parse_memory(text: &str) -> Option<Memory> {
    let bytes = |name: &str| {
        let value = text.lines().find_map(|line| line.strip_prefix(name))?;
        let kib: u64 = value.trim().strip_suffix("kB")?.trim().parse().ok()?;
        kib.checked_mul(1024)
    };
    let total = bytes("MemTotal:")?;
    // Unlike the free memory, this includes caches that are given up when they are needed.
    let available = bytes("MemAvailable:")?;
    Some(Memory {
        used: total.saturating_sub(available),
        total,
    })
}

/// Since the start of the machine, of all cores together.
#[derive(Debug, PartialEq)]
pub struct CpuTime {
    idle: u64,
    total: u64,
}

impl CpuTime {
    /// `None` if no time has passed.
    pub fn usage_percent_since(&self, earlier: &Self) -> Option<f64> {
        let total = self.total.checked_sub(earlier.total).filter(|t| *t > 0)?;
        // The kernel can correct the idle time a bit in both directions.
        let idle = self.idle.saturating_sub(earlier.idle).min(total);
        Some((total - idle) as f64 / total as f64 * 100.0)
    }
}

pub fn cpu_time() -> io::Result<CpuTime> {
    parse_cpu_time(&fs::read_to_string("/proc/stat")?)
        .ok_or_else(|| io::Error::other("unexpected content of /proc/stat"))
}

fn parse_cpu_time(text: &str) -> Option<CpuTime> {
    let line = text.lines().find_map(|line| line.strip_prefix("cpu "))?;
    // user, nice, system, idle, iowait, irq, softirq and steal. The times of guests come after these,
    // but are already included in the first two.
    let times: Option<Vec<u64>> = line
        .split_whitespace()
        .take(8)
        .map(|time| time.parse().ok())
        .collect();
    let times = times.filter(|times| times.len() == 8)?;
    Some(CpuTime {
        idle: times[3] + times[4],
        total: times.iter().sum(),
    })
}

#[cfg(test)]
mod tests {
    use super::*;

    #[test]
    fn counts_caches_as_available_memory() {
        let text = "MemTotal:       1000 kB\nMemFree:         100 kB\nMemAvailable:    600 kB\n";
        let memory = parse_memory(text).unwrap();
        assert_eq!((memory.used, memory.total), (400 * 1024, 1000 * 1024));
        assert!(parse_memory("MemTotal: 1000 kB\n").is_none());
    }

    #[test]
    fn calculates_the_cpu_usage() {
        let parse = |text| parse_cpu_time(text).unwrap();
        let first = parse("cpu  10 0 10 70 10 0 0 0 5 0\ncpu0 1 1 1 1 1 1 1 1 1 1\n");
        assert_eq!(
            first,
            CpuTime {
                idle: 80,
                total: 100
            }
        );
        let second = parse("cpu  40 0 20 120 20 0 0 0 9 0\n");
        assert_eq!(second.usage_percent_since(&first), Some(40.0));
        assert_eq!(first.usage_percent_since(&first), None);
        assert_eq!(first.usage_percent_since(&second), None);
        assert!(parse_cpu_time("cpu  1 2 3\n").is_none());
        assert!(parse_cpu_time("cpu0 1 2 3 4 5 6 7 8\n").is_none());
    }
}
