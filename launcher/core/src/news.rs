//! Java Edition news and patch notes from Mojang's launcher content feeds.

use std::time::Duration;

use serde::{Deserialize, Serialize};

use crate::error::Result;
use crate::http::{Fetched, Http, Request};

pub const NEWS_URL: &str = "https://launchercontent.mojang.com/v2/news.json";
pub const PATCH_NOTES_URL: &str = "https://launchercontent.mojang.com/v2/javaPatchNotes.json";
const CONTENT_BASE: &str = "https://launchercontent.mojang.com";
const JAVA_CATEGORY: &str = "Minecraft: Java Edition";
const FEED_MAX_AGE: Duration = Duration::from_secs(30 * 60);
pub const NEWS_LIMIT: usize = 12;
pub const PATCH_NOTES_LIMIT: usize = 12;

#[derive(Debug, Clone, Deserialize)]
struct NewsFeed {
    entries: Vec<RawNews>,
}

#[derive(Debug, Clone, Deserialize)]
struct RawNews {
    id: String,
    title: String,
    #[serde(default)]
    tag: Option<String>,
    #[serde(default)]
    category: String,
    #[serde(default)]
    date: String,
    #[serde(default)]
    text: String,
    #[serde(rename = "newsPageImage")]
    news_page_image: Option<RawImage>,
    #[serde(rename = "playPageImage")]
    play_page_image: Option<RawImage>,
    #[serde(rename = "readMoreLink")]
    read_more_link: Option<String>,
}

#[derive(Debug, Clone, Deserialize)]
struct RawImage {
    url: String,
}

#[derive(Debug, Clone, Deserialize)]
struct PatchFeed {
    entries: Vec<RawPatch>,
}

#[derive(Debug, Clone, Deserialize)]
struct RawPatch {
    id: String,
    title: String,
    version: String,
    #[serde(rename = "type")]
    kind: String,
    #[serde(default)]
    date: String,
    #[serde(rename = "shortText", default)]
    short_text: String,
    image: Option<RawImage>,
}

#[derive(Debug, Clone, Serialize, PartialEq, Eq)]
pub struct NewsItem {
    pub id: String,
    pub title: String,
    pub tag: Option<String>,
    pub date: String,
    pub text: String,
    pub image_url: Option<String>,
    /// HTTPS link to the full article, if Mojang provides one.
    pub link: Option<String>,
}

#[derive(Debug, Clone, Serialize, PartialEq, Eq)]
pub struct PatchNote {
    pub id: String,
    pub title: String,
    pub version: String,
    /// `release` or `snapshot`.
    pub kind: String,
    pub date: String,
    pub summary: String,
    pub image_url: Option<String>,
    /// The version's page on the Minecraft Wiki, for releases.
    pub link: Option<String>,
}

pub async fn java_news(http: &Http, refresh: bool) -> Result<Fetched<Vec<NewsItem>>> {
    let feed: Fetched<NewsFeed> = http
        .get_json(Request { url: NEWS_URL, cache_name: "news.json", max_age: FEED_MAX_AGE, sha1: None, refresh })
        .await?;
    Ok(feed.map(|f| select_java_news(f, NEWS_LIMIT)))
}

pub async fn patch_notes(http: &Http, refresh: bool) -> Result<Fetched<Vec<PatchNote>>> {
    let feed: Fetched<PatchFeed> = http
        .get_json(Request {
            url: PATCH_NOTES_URL,
            cache_name: "java_patch_notes.json",
            max_age: FEED_MAX_AGE,
            sha1: None,
            refresh,
        })
        .await?;
    Ok(feed.map(|f| select_patch_notes(f, PATCH_NOTES_LIMIT)))
}

fn select_java_news(feed: NewsFeed, limit: usize) -> Vec<NewsItem> {
    feed.entries
        .into_iter()
        .filter(|e| e.category == JAVA_CATEGORY)
        .take(limit)
        .map(|e| NewsItem {
            image_url: e.news_page_image.or(e.play_page_image).and_then(|i| content_url(&i.url)),
            link: e.read_more_link.filter(|l| l.starts_with("https://")),
            id: e.id,
            title: e.title,
            tag: e.tag.filter(|t| !t.is_empty()),
            date: e.date,
            text: e.text,
        })
        .collect()
}

fn select_patch_notes(feed: PatchFeed, limit: usize) -> Vec<PatchNote> {
    feed.entries
        .into_iter()
        .take(limit)
        .map(|e| PatchNote {
            image_url: e.image.and_then(|i| content_url(&i.url)),
            link: (e.kind == "release")
                .then(|| format!("https://minecraft.wiki/w/Java_Edition_{}", url_path_segment(&e.version))),
            summary: e.short_text.replace("\r\n", "\n").trim().to_string(),
            id: e.id,
            title: e.title,
            version: e.version,
            kind: e.kind,
            date: e.date,
        })
        .collect()
}

/// Turn a feed image path into an absolute URL on Mojang's content host. Anything else is dropped,
/// because the launcher's content security policy only allows images from that host.
fn content_url(path: &str) -> Option<String> {
    if path.starts_with('/') && !path.starts_with("//") {
        Some(format!("{CONTENT_BASE}{path}"))
    } else if path.starts_with(&format!("{CONTENT_BASE}/")) {
        Some(path.to_string())
    } else {
        None
    }
}

fn url_path_segment(text: &str) -> String {
    text.chars()
        .map(|c| if c.is_ascii_alphanumeric() || matches!(c, '.' | '-' | '_') { c.to_string() } else { "_".into() })
        .collect()
}

#[cfg(test)]
mod tests {
    use super::*;

    #[test]
    fn keeps_only_java_news_and_safe_urls() {
        let feed: NewsFeed = serde_json::from_str(
            r#"{ "version": 1, "entries": [
                { "id": "1", "title": "Bedrock thing", "category": "Minecraft for Windows", "date": "2026-12-17",
                  "text": "x", "readMoreLink": "https://www.minecraft.net/a" },
                { "id": "2", "title": "Java thing", "tag": "News", "category": "Minecraft: Java Edition",
                  "date": "2026-12-16", "text": "y",
                  "newsPageImage": { "title": "i", "url": "/v2/images/a.png" },
                  "readMoreLink": "https://www.minecraft.net/b" },
                { "id": "3", "title": "Java with odd data", "category": "Minecraft: Java Edition",
                  "date": "2026-12-15", "playPageImage": { "url": "https://evil.example/x.png" },
                  "readMoreLink": "javascript:alert(1)" }
            ] }"#,
        )
        .unwrap();
        let items = select_java_news(feed, 10);
        assert_eq!(items.len(), 2);
        assert_eq!(items[0].title, "Java thing");
        assert_eq!(items[0].image_url.as_deref(), Some("https://launchercontent.mojang.com/v2/images/a.png"));
        assert_eq!(items[0].link.as_deref(), Some("https://www.minecraft.net/b"));
        assert_eq!(items[1].image_url, None);
        assert_eq!(items[1].link, None);
    }

    #[test]
    fn patch_notes_link_releases_to_the_wiki() {
        let feed: PatchFeed = serde_json::from_str(
            r#"{ "version": 1, "entries": [
                { "id": "26-4-1", "title": "Minecraft: Java Edition 26.4.1", "version": "26.4.1", "type": "release",
                  "date": "2026-12-17T14:36:40.000Z", "shortText": "Fixes.\r\nMore fixes.",
                  "image": { "title": "t", "url": "/v2/images/p.jpg" }, "contentPath": "javaPatchNotes/26-4-1.json" },
                { "id": "26w01a", "title": "Snapshot", "version": "26.5-snapshot-1", "type": "snapshot",
                  "date": "2026-12-20T00:00:00.000Z", "shortText": "New things." }
            ] }"#,
        )
        .unwrap();
        let notes = select_patch_notes(feed, 10);
        assert_eq!(notes[0].summary, "Fixes.\nMore fixes.");
        assert_eq!(notes[0].link.as_deref(), Some("https://minecraft.wiki/w/Java_Edition_26.4.1"));
        assert_eq!(notes[1].link, None);
        assert_eq!(notes[1].image_url, None);
    }
}
