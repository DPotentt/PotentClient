//! Prints the GPU report as JSON. Useful for checking what the launcher will detect on a machine.

fn main() {
    std::process::exit(potent_launcher_core::gpu::probe_main());
}
