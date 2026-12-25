//! GPU detection through Vulkan.
//!
//! The launcher runs [`probe`] in a child process ([`probe_in_child`]), so a faulty graphics driver
//! that crashes or hangs during detection cannot take the launcher down with it.
//!
//! Each device is checked against the "Minecraft base required" feature set of Minecraft 26.4.1's own
//! Vulkan backend (read from `com.mojang.renderpearl.backend.vulkan.VulkanFeatureSets`). Other game
//! versions may need something different.

use std::ffi::CStr;
use std::path::Path;
use std::process::Stdio;
use std::time::Duration;

use ash::vk;
use serde::{Deserialize, Serialize};

use crate::error::{CoreError, Result};

/// How long the child process may take.
const CHILD_TIMEOUT: Duration = Duration::from_secs(15);
/// Command-line flag that makes the launcher executable print a GPU report and exit.
pub const PROBE_FLAG: &str = "--gpu-probe";
/// The Minecraft version whose Vulkan requirements are checked.
pub const REQUIREMENTS_FROM: &str = "26.4.1";

const REQUIRED_EXTENSIONS: [&CStr; 3] =
    [c"VK_KHR_swapchain", c"VK_KHR_synchronization2", c"VK_EXT_vertex_attribute_divisor"];

#[derive(Debug, Clone, PartialEq, Eq, Serialize, Deserialize)]
pub struct GpuReport {
    pub vulkan: VulkanReport,
    /// The Minecraft version whose requirements `meets_minecraft_vulkan` refers to.
    pub requirements_from: String,
}

#[derive(Debug, Clone, PartialEq, Eq, Serialize, Deserialize)]
pub struct VulkanReport {
    pub available: bool,
    /// Vulkan version supported by the installed loader.
    pub instance_version: Option<String>,
    pub devices: Vec<VulkanDevice>,
    /// Why Vulkan is unavailable, if it is.
    pub error: Option<String>,
}

#[derive(Debug, Clone, PartialEq, Eq, Serialize, Deserialize)]
pub struct VulkanDevice {
    pub name: String,
    /// `integrated`, `discrete`, `virtual`, `cpu` (software rendering) or `other`.
    pub device_type: String,
    pub api_version: String,
    pub driver_name: Option<String>,
    pub driver_info: Option<String>,
    pub vendor_id: u32,
    pub device_id: u32,
    /// Whether the device has everything Minecraft's Vulkan backend requires.
    pub meets_minecraft_vulkan: bool,
    /// What is missing, if anything.
    pub missing: Vec<String>,
}

/// Entry point for the child process: print the report as JSON on stdout. Returns the exit code.
pub fn probe_main() -> i32 {
    match serde_json::to_string(&probe()) {
        Ok(json) => {
            println!("{json}");
            0
        }
        Err(e) => {
            eprintln!("could not encode GPU report: {e}");
            1
        }
    }
}

/// Run the probe in a child process: `exe --gpu-probe`. `exe` is normally the launcher itself.
pub async fn probe_in_child(exe: &Path) -> Result<GpuReport> {
    let child = tokio::process::Command::new(exe)
        .arg(PROBE_FLAG)
        .stdin(Stdio::null())
        .stdout(Stdio::piped())
        .stderr(Stdio::piped())
        .kill_on_drop(true)
        .spawn()
        .map_err(|e| CoreError::io(exe, e))?;
    let output = tokio::time::timeout(CHILD_TIMEOUT, child.wait_with_output())
        .await
        .map_err(|_| {
            CoreError::Invalid(format!(
                "GPU detection did not finish within {} seconds. The graphics driver may be stuck.",
                CHILD_TIMEOUT.as_secs()
            ))
        })?
        .map_err(|e| CoreError::io(exe, e))?;
    if !output.status.success() {
        return Err(CoreError::Invalid(format!(
            "GPU detection stopped unexpectedly ({}). The graphics driver may have crashed.",
            output.status
        )));
    }
    let stdout = String::from_utf8_lossy(&output.stdout);
    let line = stdout.lines().rev().find(|l| l.trim_start().starts_with('{')).unwrap_or("");
    serde_json::from_str(line)
        .map_err(|e| CoreError::Parse { what: "the GPU detection process".to_string(), message: e.to_string() })
}

/// Detect Vulkan devices in this process.
pub fn probe() -> GpuReport {
    let vulkan = match probe_vulkan() {
        Ok(report) => report,
        Err(error) => {
            VulkanReport { available: false, instance_version: None, devices: Vec::new(), error: Some(error) }
        }
    };
    GpuReport { vulkan, requirements_from: REQUIREMENTS_FROM.to_string() }
}

fn version_string(v: u32) -> String {
    format!("{}.{}.{}", vk::api_version_major(v), vk::api_version_minor(v), vk::api_version_patch(v))
}

fn device_type_name(t: vk::PhysicalDeviceType) -> &'static str {
    match t {
        vk::PhysicalDeviceType::INTEGRATED_GPU => "integrated",
        vk::PhysicalDeviceType::DISCRETE_GPU => "discrete",
        vk::PhysicalDeviceType::VIRTUAL_GPU => "virtual",
        vk::PhysicalDeviceType::CPU => "cpu",
        _ => "other",
    }
}

fn c_text(text: std::result::Result<&CStr, std::ffi::FromBytesUntilNulError>) -> Option<String> {
    text.ok().map(|c| c.to_string_lossy().trim().to_string()).filter(|s| !s.is_empty())
}

/// Destroys the Vulkan instance when dropped, on every return path.
struct InstanceGuard(ash::Instance);

impl Drop for InstanceGuard {
    fn drop(&mut self) {
        // SAFETY: the instance was created by this module, no child objects remain, and it is
        // destroyed exactly once.
        unsafe { self.0.destroy_instance(None) };
    }
}

fn probe_vulkan() -> std::result::Result<VulkanReport, String> {
    // SAFETY: loading the system Vulkan loader library. Failure is reported, not fatal.
    let entry = unsafe { ash::Entry::load() }.map_err(|e| format!("No Vulkan loader found: {e}"))?;
    // SAFETY: valid entry; this call has no other preconditions.
    let instance_version = unsafe { entry.try_enumerate_instance_version() }
        .map_err(|e| format!("Vulkan loader error: {e}"))?
        .unwrap_or(vk::API_VERSION_1_0);

    let requested = instance_version.min(vk::API_VERSION_1_3);
    let app_info = vk::ApplicationInfo::default().application_name(c"Potent Client GPU probe").api_version(requested);
    let create_info = vk::InstanceCreateInfo::default().application_info(&app_info);
    // SAFETY: create_info and app_info are valid for the duration of the call.
    let instance =
        unsafe { entry.create_instance(&create_info, None) }.map_err(|e| format!("Could not start Vulkan: {e}"))?;
    let instance = InstanceGuard(instance);

    // SAFETY: valid instance.
    let physical_devices = unsafe { instance.0.enumerate_physical_devices() }
        .map_err(|e| format!("Could not list Vulkan devices: {e}"))?;

    let devices =
        physical_devices.into_iter().map(|pd| describe_device(&instance.0, pd, requested)).collect::<Vec<_>>();

    Ok(VulkanReport {
        available: !devices.is_empty(),
        instance_version: Some(version_string(instance_version)),
        error: devices.is_empty().then(|| "Vulkan works but reports no devices.".to_string()),
        devices,
    })
}

fn describe_device(instance: &ash::Instance, pd: vk::PhysicalDevice, instance_api: u32) -> VulkanDevice {
    // SAFETY: `pd` comes from this instance; these queries have no other preconditions.
    let props = unsafe { instance.get_physical_device_properties(pd) };
    let api = props.api_version;
    let usable_api = api.min(instance_api);
    let has_1_2 = usable_api >= vk::API_VERSION_1_2;

    // SAFETY: as above.
    let extensions = unsafe { instance.enumerate_device_extension_properties(pd) }.unwrap_or_default();
    let has_extension = |name: &CStr| extensions.iter().any(|e| e.extension_name_as_c_str() == Ok(name));

    let mut driver = vk::PhysicalDeviceDriverProperties::default();
    if has_1_2 {
        let mut props2 = vk::PhysicalDeviceProperties2::default().push_next(&mut driver);
        // SAFETY: Vulkan 1.2 guarantees PhysicalDeviceDriverProperties in the chain is understood.
        unsafe { instance.get_physical_device_properties2(pd, &mut props2) };
    }

    let mut missing: Vec<String> = Vec::new();
    if !has_1_2 {
        missing.push(format!("Vulkan 1.2 (this device offers {})", version_string(api)));
    }
    for ext in REQUIRED_EXTENSIONS {
        if !has_extension(ext) {
            missing.push(ext.to_string_lossy().into_owned());
        }
    }

    if has_1_2 {
        let has_sync2 = has_extension(c"VK_KHR_synchronization2") || usable_api >= vk::API_VERSION_1_3;
        let has_divisor = has_extension(c"VK_EXT_vertex_attribute_divisor");
        let mut v11 = vk::PhysicalDeviceVulkan11Features::default();
        let mut v12 = vk::PhysicalDeviceVulkan12Features::default();
        let mut sync2 = vk::PhysicalDeviceSynchronization2Features::default();
        let mut divisor = vk::PhysicalDeviceVertexAttributeDivisorFeaturesEXT::default();
        let mut features2 = vk::PhysicalDeviceFeatures2::default().push_next(&mut v11).push_next(&mut v12);
        if has_sync2 {
            features2 = features2.push_next(&mut sync2);
        }
        if has_divisor {
            features2 = features2.push_next(&mut divisor);
        }
        // SAFETY: only structures for supported versions and extensions are chained.
        unsafe { instance.get_physical_device_features2(pd, &mut features2) };
        let base = features2.features;

        let checks = [
            ("multiDrawIndirect", base.multi_draw_indirect),
            ("drawIndirectFirstInstance", base.draw_indirect_first_instance),
            ("samplerAnisotropy", base.sampler_anisotropy),
            ("shaderDrawParameters", v11.shader_draw_parameters),
            ("timelineSemaphore", v12.timeline_semaphore),
            ("hostQueryReset", v12.host_query_reset),
            ("synchronization2", sync2.synchronization2),
            ("vertexAttributeInstanceRateDivisor", divisor.vertex_attribute_instance_rate_divisor),
        ];
        for (name, supported) in checks {
            if supported != vk::TRUE {
                missing.push(format!("feature {name}"));
            }
        }
    }

    VulkanDevice {
        name: c_text(props.device_name_as_c_str()).unwrap_or_else(|| "Unknown device".to_string()),
        device_type: device_type_name(props.device_type).to_string(),
        api_version: version_string(api),
        driver_name: has_1_2.then(|| c_text(driver.driver_name_as_c_str())).flatten(),
        driver_info: has_1_2.then(|| c_text(driver.driver_info_as_c_str())).flatten(),
        vendor_id: props.vendor_id,
        device_id: props.device_id,
        meets_minecraft_vulkan: missing.is_empty(),
        missing,
    }
}

#[cfg(test)]
mod tests {
    use super::*;

    #[test]
    fn probe_never_panics_and_is_consistent() {
        let report = probe();
        assert_eq!(report.requirements_from, REQUIREMENTS_FROM);
        if report.vulkan.available {
            assert!(!report.vulkan.devices.is_empty());
            for d in &report.vulkan.devices {
                assert_eq!(d.meets_minecraft_vulkan, d.missing.is_empty(), "{d:?}");
            }
        } else {
            assert!(report.vulkan.error.is_some());
        }
        let json = serde_json::to_string(&report).unwrap();
        let back: GpuReport = serde_json::from_str(&json).unwrap();
        assert_eq!(back, report);
    }
}
