//! Operating system, CPU and memory information.

use serde::Serialize;
use sysinfo::{CpuRefreshKind, MemoryRefreshKind, RefreshKind, System};

const MIB: u64 = 1024 * 1024;

#[derive(Debug, Clone, Serialize)]
pub struct SystemInfo {
    pub os: String,
    pub os_version: Option<String>,
    pub kernel: Option<String>,
    pub arch: String,
    pub cpu: String,
    pub logical_cores: usize,
    pub physical_cores: Option<usize>,
    pub total_memory_mb: u64,
    pub available_memory_mb: u64,
}

/// Read system information. Takes a few milliseconds; call it off the UI thread. Values the OS
/// won't report are left empty rather than failing the whole call.
pub fn system_info() -> SystemInfo {
    let sys = System::new_with_specifics(
        RefreshKind::nothing().with_memory(MemoryRefreshKind::nothing().with_ram()).with_cpu(CpuRefreshKind::nothing()),
    )
    .ok();
    let cpus = sys.as_ref().map(|s| s.cpus()).unwrap_or_default();
    let cpu = cpus
        .first()
        .map(|c| c.brand().trim().to_string())
        .filter(|b| !b.is_empty())
        .unwrap_or_else(|| "Unknown CPU".to_string());
    let logical_cores = std::thread::available_parallelism().map(|n| n.get()).unwrap_or(cpus.len().max(1));
    SystemInfo {
        os: System::name().unwrap_or_else(|_| std::env::consts::OS.to_string()),
        os_version: System::os_version().ok(),
        kernel: System::kernel_version().ok(),
        arch: std::env::consts::ARCH.to_string(),
        cpu,
        logical_cores,
        physical_cores: System::physical_core_count().ok(),
        total_memory_mb: sys.as_ref().map_or(0, |s| s.total_memory() / MIB),
        available_memory_mb: sys.as_ref().map_or(0, |s| s.available_memory() / MIB),
    }
}

/// Total RAM in MiB, or `None` if it can't be read.
pub fn total_memory_mb() -> Option<u64> {
    let sys =
        System::new_with_specifics(RefreshKind::nothing().with_memory(MemoryRefreshKind::nothing().with_ram())).ok()?;
    let total = sys.total_memory() / MIB;
    (total > 0).then_some(total)
}

#[cfg(test)]
mod tests {
    use super::*;

    #[test]
    fn reports_plausible_values() {
        let info = system_info();
        assert!(info.logical_cores >= 1);
        assert!(info.total_memory_mb > 256, "{info:?}");
        assert!(info.available_memory_mb <= info.total_memory_mb);
        assert_eq!(total_memory_mb(), Some(info.total_memory_mb));
    }
}
