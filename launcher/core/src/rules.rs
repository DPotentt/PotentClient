//! The allow/disallow rules in Mojang's version files: which libraries and arguments apply to this
//! computer and this launch.

use std::collections::BTreeMap;

use serde::Deserialize;
use serde::de::IgnoredAny;

/// The computer, described with the names Mojang's rules use.
#[derive(Debug, Clone, PartialEq, Eq)]
pub struct Platform {
    /// `linux`, `windows` or `osx`.
    pub os: &'static str,
    /// `x86` (32-bit), `x86_64` or `arm64`.
    pub arch: &'static str,
    /// Dotted version of the operating system, such as `10.0.26100`. Only Windows rules use it.
    pub os_version: Option<String>,
}

impl Platform {
    pub fn current() -> Self {
        let os = if cfg!(windows) {
            "windows"
        } else if cfg!(target_os = "macos") {
            "osx"
        } else {
            "linux"
        };
        let arch = match std::env::consts::ARCH {
            "aarch64" => "arm64",
            other => other,
        };
        Self { os, arch, os_version: if cfg!(windows) { windows_version() } else { None } }
    }

    /// The name of this platform in Mojang's list of Java runtimes. `None` when Mojang offers no
    /// runtime for it.
    pub fn java_runtime_key(&self) -> Option<&'static str> {
        match (self.os, self.arch) {
            ("linux", "x86_64") => Some("linux"),
            ("linux", "x86") => Some("linux-i386"),
            ("windows", "x86_64") => Some("windows-x64"),
            ("windows", "x86") => Some("windows-x86"),
            ("windows", "arm64") => Some("windows-arm64"),
            ("osx", "x86_64") => Some("mac-os"),
            ("osx", "arm64") => Some("mac-os-arm64"),
            _ => None,
        }
    }
}

/// `10.0.<build>`, the form Mojang's rules compare with. Windows 10 and 11 both report 10.0.
fn windows_version() -> Option<String> {
    let kernel = sysinfo::System::kernel_version().ok()?;
    Some(if kernel.contains('.') { kernel } else { format!("10.0.{kernel}") })
}

/// Optional parts of a launch that some arguments depend on.
#[derive(Debug, Clone, Copy, Default, PartialEq, Eq)]
pub struct Features {
    /// Minecraft's own free demo.
    pub demo: bool,
    /// The launcher sets the window size.
    pub custom_resolution: bool,
}

impl Features {
    fn get(self, name: &str) -> bool {
        match name {
            "is_demo_user" => self.demo,
            "has_custom_resolution" => self.custom_resolution,
            // Quick play (joining a world or server directly) isn't offered, and unknown features
            // are off.
            _ => false,
        }
    }
}

#[derive(Debug, Clone, Copy, PartialEq, Eq, Deserialize)]
#[serde(rename_all = "snake_case")]
enum Action {
    Allow,
    Disallow,
}

#[derive(Debug, Clone, Deserialize)]
pub struct Rule {
    action: Action,
    #[serde(default)]
    os: Option<OsRule>,
    #[serde(default)]
    features: Option<BTreeMap<String, bool>>,
    /// Conditions this launcher doesn't know. A rule with any of them never matches.
    #[serde(flatten)]
    unknown: BTreeMap<String, IgnoredAny>,
}

#[derive(Debug, Clone, Deserialize)]
struct OsRule {
    name: Option<String>,
    arch: Option<String>,
    /// A regular expression, only in versions older than this launcher supports.
    version: Option<String>,
    #[serde(rename = "versionRange")]
    version_range: Option<VersionRange>,
    #[serde(flatten)]
    unknown: BTreeMap<String, IgnoredAny>,
}

#[derive(Debug, Clone, Deserialize)]
struct VersionRange {
    min: Option<String>,
    max: Option<String>,
}

impl VersionRange {
    /// From `min` up to, but not including, `max`. An unknown version counts as a recent one.
    fn contains(&self, version: Option<&str>) -> bool {
        let Some(version) = version else { return self.max.is_none() };
        let version = numbers(version);
        self.min.as_deref().is_none_or(|min| version >= numbers(min))
            && self.max.as_deref().is_none_or(|max| version < numbers(max))
    }
}

fn numbers(version: &str) -> Vec<u64> {
    version.split('.').map(|part| part.parse().unwrap_or(0)).collect()
}

impl Rule {
    fn matches(&self, platform: &Platform, features: Features) -> bool {
        let os_matches = self.os.as_ref().is_none_or(|os| {
            os.name.as_deref().is_none_or(|name| name == platform.os)
                && os.arch.as_deref().is_none_or(|arch| arch == platform.arch)
                && os.version.is_none()
                && os.unknown.is_empty()
                && os.version_range.as_ref().is_none_or(|range| range.contains(platform.os_version.as_deref()))
        });
        let features_match =
            self.features.as_ref().is_none_or(|wanted| wanted.iter().all(|(name, on)| features.get(name) == *on));
        os_matches && features_match && self.unknown.is_empty()
    }
}

/// Mojang's rule logic: no rules means allowed. Otherwise the last matching rule decides, and
/// nothing matching means not allowed.
pub fn allowed(rules: &[Rule], platform: &Platform, features: Features) -> bool {
    if rules.is_empty() {
        return true;
    }
    rules.iter().rev().find(|rule| rule.matches(platform, features)).is_some_and(|rule| rule.action == Action::Allow)
}

#[cfg(test)]
pub(crate) mod tests {
    use super::*;

    pub(crate) fn platform(os: &'static str, arch: &'static str, version: Option<&str>) -> Platform {
        Platform { os, arch, os_version: version.map(str::to_string) }
    }

    fn check(rules: &str, platform: &Platform, features: Features) -> bool {
        allowed(&serde_json::from_str::<Vec<Rule>>(rules).unwrap(), platform, features)
    }

    #[test]
    fn os_rules() {
        let linux = platform("linux", "x86_64", None);
        let none = Features::default();
        assert!(check("[]", &linux, none));
        assert!(check(r#"[{"action":"allow","os":{"name":"linux"}}]"#, &linux, none));
        assert!(!check(r#"[{"action":"allow","os":{"name":"osx"}}]"#, &linux, none));
        // "Everywhere except macOS", the form older libraries use.
        let except_mac = r#"[{"action":"allow"},{"action":"disallow","os":{"name":"osx"}}]"#;
        assert!(check(except_mac, &linux, none));
        assert!(!check(except_mac, &platform("osx", "arm64", None), none));
        // "x86" means 32-bit.
        let x86 = r#"[{"action":"allow","os":{"arch":"x86"}}]"#;
        assert!(!check(x86, &linux, none));
        assert!(check(x86, &platform("windows", "x86", None), none));
    }

    #[test]
    fn windows_version_ranges() {
        let new = r#"[{"action":"allow","os":{"name":"windows","versionRange":{"min":"10.0.17134"}}}]"#;
        let old = r#"[{"action":"allow","os":{"name":"windows","versionRange":{"max":"10.0.17134"}}}]"#;
        let none = Features::default();
        for (version, is_new) in
            [(Some("10.0.26100"), true), (Some("10.0.17134"), true), (Some("10.0.9200"), false), (None, true)]
        {
            let windows = platform("windows", "x86_64", version);
            assert_eq!(check(new, &windows, none), is_new, "{version:?}");
            assert_eq!(check(old, &windows, none), !is_new, "{version:?}");
        }
    }

    #[test]
    fn feature_rules() {
        let linux = platform("linux", "x86_64", None);
        let demo = r#"[{"action":"allow","features":{"is_demo_user":true}}]"#;
        assert!(!check(demo, &linux, Features::default()));
        assert!(check(demo, &linux, Features { demo: true, ..Features::default() }));
        let quick_play = r#"[{"action":"allow","features":{"has_quick_plays_support":true}}]"#;
        assert!(!check(quick_play, &linux, Features { demo: true, custom_resolution: true }));
    }

    #[test]
    fn rules_with_unknown_conditions_never_match() {
        let linux = platform("linux", "x86_64", None);
        let none = Features::default();
        assert!(!check(r#"[{"action":"allow","moon_phase":"full"}]"#, &linux, none));
        assert!(!check(r#"[{"action":"allow","os":{"name":"linux","distro":"mint"}}]"#, &linux, none));
        assert!(check(r#"[{"action":"allow"},{"action":"disallow","moon_phase":"full"}]"#, &linux, none));
    }

    #[test]
    fn java_runtime_names() {
        assert_eq!(platform("linux", "x86_64", None).java_runtime_key(), Some("linux"));
        assert_eq!(platform("windows", "arm64", None).java_runtime_key(), Some("windows-arm64"));
        assert_eq!(platform("linux", "arm64", None).java_runtime_key(), None);
        assert!(["linux", "windows", "osx"].contains(&Platform::current().os));
    }
}
