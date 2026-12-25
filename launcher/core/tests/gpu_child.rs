//! The launcher detects the GPU in a child process. This runs the real child-process path.

use std::path::Path;

#[tokio::test]
async fn gpu_probe_runs_in_a_child_process() {
    let exe = Path::new(env!("CARGO_BIN_EXE_potent-gpu-probe"));
    let report = potent_launcher_core::gpu::probe_in_child(exe).await.expect("child probe failed");
    assert_eq!(report, potent_launcher_core::gpu::probe());
}

#[tokio::test]
async fn a_missing_probe_program_is_an_error() {
    let missing = Path::new("/definitely/not/a/launcher");
    assert!(potent_launcher_core::gpu::probe_in_child(missing).await.is_err());
}
