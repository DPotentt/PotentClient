//! Version numbers and ranges the way Fabric reads them, so that a warning comes exactly when Fabric would refuse.
//! Compared with Fabric Loader's own code by the test `agrees_with_fabric`.

use std::cmp::Ordering;

#[derive(Debug, Clone, PartialEq, Eq)]
pub enum Version {
    Semantic {
        numbers: Vec<i32>,
        prerelease: Option<String>,
    },
    /// Anything else can only be the same or not.
    Text(String),
}

/// The numbers may end with a wildcard, as in `1.21.x`. Returns whether they do.
fn semantic(text: &str) -> Option<(Version, bool)> {
    let text = text.split_once('+').map_or(text, |(version, _)| version);
    let (numbers, prerelease) = match text.split_once('-') {
        Some((numbers, prerelease)) => (numbers, Some(prerelease)),
        None => (text, None),
    };
    let fine = |c: char| c.is_ascii_alphanumeric() || c == '-' || c == '.';
    if prerelease.is_some_and(|text| !text.chars().all(fine) || !text.is_empty() && text.split('.').any(str::is_empty))
    {
        return None;
    }
    let mut parts: Vec<&str> = numbers.split('.').collect();
    let has_wildcard = parts.len() > 1 && matches!(parts.last(), Some(&("x" | "X" | "*")));
    if has_wildcard {
        parts.pop();
    }
    let numbers = parts
        .iter()
        .map(|part| part.bytes().all(|b| b.is_ascii_digit()).then(|| part.parse::<i32>().ok()).flatten())
        .collect::<Option<Vec<i32>>>()?;
    if has_wildcard && prerelease.is_some() {
        return None;
    }
    Some((Version::Semantic { numbers, prerelease: prerelease.map(str::to_string) }, has_wildcard))
}

fn compare_prerelease(a: &str, b: &str) -> Ordering {
    let is_number = |text: &str| text == "0" || !text.starts_with('0') && text.bytes().all(|b| b.is_ascii_digit());
    let (mut a, mut b) = (a.split('.').filter(|p| !p.is_empty()), b.split('.').filter(|p| !p.is_empty()));
    loop {
        let order = match (a.next(), b.next()) {
            (None, None) => return Ordering::Equal,
            (None, Some(_)) => Ordering::Less,
            (Some(_), None) => Ordering::Greater,
            (Some(a), Some(b)) => match (is_number(a), is_number(b)) {
                (true, true) => a.len().cmp(&b.len()).then_with(|| a.cmp(b)),
                (true, false) => Ordering::Less,
                (false, true) => Ordering::Greater,
                (false, false) => a.cmp(b),
            },
        };
        if order != Ordering::Equal {
            return order;
        }
    }
}

impl Version {
    pub fn parse(text: &str) -> Self {
        match semantic(text) {
            Some((version, false)) => version,
            _ => Self::Text(text.to_string()),
        }
    }

    /// Nothing if one of the two isn't made of numbers.
    fn compare(&self, other: &Self) -> Option<Ordering> {
        let (Self::Semantic { numbers: a, prerelease: pre_a }, Self::Semantic { numbers: b, prerelease: pre_b }) =
            (self, other)
        else {
            return None;
        };
        let at = |numbers: &[i32], i: usize| numbers.get(i).copied().unwrap_or(0);
        let numbers =
            (0..a.len().max(b.len())).map(|i| at(a, i).cmp(&at(b, i))).find(|order| *order != Ordering::Equal);
        Some(numbers.unwrap_or_else(|| match (pre_a, pre_b) {
            (None, None) => Ordering::Equal,
            (Some(_), None) => Ordering::Less,
            (None, Some(_)) => Ordering::Greater,
            (Some(a), Some(b)) => compare_prerelease(a, b),
        }))
    }

    fn number(&self, i: usize) -> i32 {
        match self {
            Self::Semantic { numbers, .. } => numbers.get(i).copied().unwrap_or(0),
            Self::Text(_) => 0,
        }
    }
}

const OPERATORS: [&str; 7] = [">=", "<=", ">", "<", "=", "~", "^"];

fn fits_term(version: &Version, term: &str) -> Option<bool> {
    let operator = OPERATORS.into_iter().find(|operator| term.starts_with(operator)).unwrap_or("");
    let text = &term[operator.len()..];
    if text.is_empty() {
        return None;
    }
    let wanted = match semantic(text) {
        Some((Version::Semantic { numbers, .. }, true)) => {
            if !matches!(operator, "" | "=") {
                return None;
            }
            let given = numbers.len();
            let least = Version::Semantic { numbers, prerelease: Some(String::new()) };
            let fits = version.compare(&least).is_some_and(Ordering::is_ge)
                && (0..given).all(|i| version.number(i) == least.number(i));
            return Some(fits);
        }
        Some((version, _)) => version,
        None => Version::Text(text.to_string()),
    };
    if matches!((&wanted, operator), (Version::Text(_), ">" | "<")) {
        return None;
    }
    let Some(order) = version.compare(&wanted) else {
        return Some(!matches!(operator, ">" | "<") && *version == wanted);
    };
    let same = |count: usize| (0..count).all(|i| version.number(i) == wanted.number(i));
    Some(match operator {
        ">=" => order.is_ge(),
        "<=" => order.is_le(),
        ">" => order.is_gt(),
        "<" => order.is_lt(),
        "~" => order.is_ge() && same(2),
        "^" => order.is_ge() && same(1),
        _ => order.is_eq(),
    })
}

/// Whether a version is in a range such as `>=1.21 <26`. Nothing if the range makes no sense.
pub fn fits(version: &Version, range: &str) -> Option<bool> {
    let terms = range.split(' ').map(str::trim).filter(|term| !term.is_empty() && *term != "*");
    terms.map(|term| fits_term(version, term)).try_fold(true, |all, term| Some(all & term?))
}

#[cfg(test)]
mod tests {
    use super::*;

    #[test]
    fn ranges_mean_what_fabric_means() {
        for (version, range, expected) in [
            ("26.4.1", "*", true),
            ("26.4.1", "", true),
            ("26.4.1", ">=1.21.11", true),
            ("26.4.1", ">=1.21.11 <26", false),
            ("26.4.1", "~26.4", true),
            ("26.4.1", "~26.3", false),
            ("26.4.1", "^26.1", true),
            ("26.4.1", "26.4", false),
            ("26.4", "=26.4.0", true),
            ("1.21.11", "=1.21.x", true),
            ("1.22", "1.21.x", false),
            ("1.21.11", "1.x", true),
            ("26.3", ">=26.3-", true),
            ("1.21.12-beta.1", "<1.21.12-", false),
            ("1.21.12-beta.1", "<1.21.12", true),
            ("0.141.7+1.21.11", ">=0.140.0+1.21.11", true),
            ("1.0-alpha.2", ">1.0-alpha.10", false),
            ("MC1.21-5", ">=1.0", false),
            ("MC1.21-5", "MC1.21-5", true),
        ] {
            assert_eq!(fits(&Version::parse(version), range), Some(expected), "{version} in {range}");
        }
        assert_eq!(fits(&Version::parse("1.0"), ">=1.x"), None);
    }

    /// 12,920 of Fabric Loader 0.20.1's own answers, made with `VersionPredicate.parse(range).test(Version.parse(version))`.
    #[test]
    #[ignore = "needs a file with Fabric's answers in FABRIC_ANSWERS"]
    fn agrees_with_fabric() {
        let answers = std::fs::read_to_string(std::env::var("FABRIC_ANSWERS").unwrap()).unwrap();
        let mut different = Vec::new();
        for line in answers.lines() {
            let parts: Vec<&str> = line.split('\t').collect();
            let ours = fits(&Version::parse(parts[0]), parts[1]).map_or("none".to_string(), |fits| fits.to_string());
            if ours != parts[2] {
                different.push(format!("{line} (ours: {ours})"));
            }
        }
        assert!(different.is_empty(), "{} differ:\n{}", different.len(), different.join("\n"));
    }
}
