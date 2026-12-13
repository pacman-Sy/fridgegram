use serde::{Deserialize, Serialize};
use std::path::Path;

use crate::error::Result;
use crate::util::{read_bounded, write_atomic};

/// User-facing policy switches. Every field defaults to the de-addicted
/// position: following-only, no ads, no suggested units. Privacy and display
/// switches default off because they are choices, not defaults forced on the
/// account.
#[derive(Debug, Clone, PartialEq, Eq, Serialize, Deserialize)]
#[serde(rename_all = "camelCase", default)]
pub struct Settings {
    /// Ask the timeline for the chronological following feed instead of the
    /// ranked feed (the `pagination_source: following` rewrite).
    pub following_only: bool,
    /// Drop inline sponsored feed units.
    pub hide_ads: bool,
    /// Drop netego / suggested-account units and suggested story reels.
    pub hide_suggestions: bool,
    /// Never report story views to Instagram.
    pub ghost_story_views: bool,
    /// Zero out like counts at the surface layer (UI also hides them).
    pub hide_like_counts: bool,
    /// App-wide desaturation filter, applied by the Compose shell.
    pub grayscale: bool,
}

impl Default for Settings {
    fn default() -> Self {
        Self {
            following_only: true,
            hide_ads: true,
            hide_suggestions: true,
            ghost_story_views: false,
            hide_like_counts: false,
            grayscale: false,
        }
    }
}

impl Settings {
    pub const FILE_NAME: &'static str = "settings.json";

    pub fn load(data_dir: &Path) -> Self {
        let path = data_dir.join(Self::FILE_NAME);
        read_bounded(&path, 64 * 1024)
            .and_then(|bytes| serde_json::from_slice::<Settings>(&bytes).ok())
            .unwrap_or_default()
    }

    pub fn save(&self, data_dir: &Path) -> Result<()> {
        let path = data_dir.join(Self::FILE_NAME);
        let bytes = serde_json::to_vec_pretty(self)?;
        write_atomic(&path, &bytes)
    }
}

#[cfg(test)]
mod tests {
    use super::*;

    #[test]
    fn defaults_are_deaddicted() {
        let s = Settings::default();
        assert!(s.following_only);
        assert!(s.hide_ads);
        assert!(s.hide_suggestions);
        assert!(!s.ghost_story_views);
    }

    #[test]
    fn missing_fields_use_defaults() {
        let parsed: Settings = serde_json::from_str(r#"{"followingOnly":false}"#).unwrap();
        assert!(!parsed.following_only);
        assert!(parsed.hide_ads);
        assert!(!parsed.grayscale);
    }

    #[test]
    fn round_trips_through_disk() {
        let dir = tempfile::tempdir().unwrap();
        let settings = Settings {
            ghost_story_views: true,
            grayscale: true,
            ..Settings::default()
        };
        settings.save(dir.path()).unwrap();
        let loaded = Settings::load(dir.path());
        assert_eq!(settings, loaded);
    }
}
