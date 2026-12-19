//! Free space per fixed drive, one sample a day, so Home can draw a trend.
//! Recorded whenever the app reads the drives and by the daily storage check.

use crate::alerts::DriveSpace;
use serde::{Deserialize, Serialize};
use std::path::Path;

/// About four months of daily samples.
pub const KEEP_DAYS: i64 = 120;
const FILE: &str = "trend.json";

#[derive(Serialize, Deserialize, Clone, Debug, PartialEq)]
#[serde(rename_all = "camelCase")]
pub struct Sample {
    /// Days since 1970-01-01 (UTC).
    pub day: i64,
    pub mount: String,
    pub free: u64,
    pub total: u64,
}

pub fn day_of(unix_secs: i64) -> i64 {
    unix_secs.div_euclid(86_400)
}

/// Replaces today's samples with `drives` (fixed drives only), drops days older
/// than [KEEP_DAYS] and keeps the list sorted by day, then drive.
pub fn add(samples: Vec<Sample>, drives: &[DriveSpace], today: i64) -> Vec<Sample> {
    let fixed: Vec<&DriveSpace> = drives.iter().filter(|d| !d.removable && d.total > 0).collect();
    let mut out: Vec<Sample> = samples
        .into_iter()
        .filter(|s| s.day > today - KEEP_DAYS && s.day <= today)
        .filter(|s| !(s.day == today && fixed.iter().any(|d| d.mount == s.mount)))
        .collect();
    out.extend(fixed.iter().map(|d| Sample { day: today, mount: d.mount.clone(), free: d.free, total: d.total }));
    out.sort_by(|a, b| a.day.cmp(&b.day).then_with(|| a.mount.cmp(&b.mount)));
    out
}

pub fn load(dir: &Path) -> Vec<Sample> {
    std::fs::read_to_string(dir.join(FILE))
        .ok()
        .and_then(|s| serde_json::from_str(&s).ok())
        .unwrap_or_default()
}

/// Records today's free space; errors are ignored because the trend is only a nicety.
pub fn record(dir: &Path, drives: &[DriveSpace], now_secs: i64) {
    let samples = add(load(dir), drives, day_of(now_secs));
    if std::fs::create_dir_all(dir).is_ok() {
        if let Ok(json) = serde_json::to_string(&samples) {
            let _ = std::fs::write(dir.join(FILE), json);
        }
    }
}

#[cfg(test)]
mod tests {
    use super::*;

    fn drive(mount: &str, free: u64, removable: bool) -> DriveSpace {
        DriveSpace { mount: mount.into(), total: 1_000, free, removable }
    }

    fn sample(day: i64, mount: &str, free: u64) -> Sample {
        Sample { day, mount: mount.into(), free, total: 1_000 }
    }

    #[test]
    fn todays_reading_replaces_the_earlier_one_and_skips_removable_drives() {
        let old = vec![sample(9, "C:\\", 500), sample(10, "C:\\", 400), sample(10, "D:\\", 300)];
        let out = add(old, &[drive("C:\\", 450, false), drive("E:\\", 1, true)], 10);
        assert_eq!(out, vec![sample(9, "C:\\", 500), sample(10, "C:\\", 450), sample(10, "D:\\", 300)]);
    }

    #[test]
    fn old_and_future_days_are_dropped() {
        let today = 1_000;
        let old = vec![sample(today - KEEP_DAYS, "C:\\", 1), sample(today - KEEP_DAYS + 1, "C:\\", 2), sample(today + 3, "C:\\", 3)];
        let out = add(old, &[], today);
        assert_eq!(out, vec![sample(today - KEEP_DAYS + 1, "C:\\", 2)]);
    }

    #[test]
    fn days_start_at_midnight_utc() {
        assert_eq!(day_of(0), 0);
        assert_eq!(day_of(86_399), 0);
        assert_eq!(day_of(86_400), 1);
        assert_eq!(day_of(-1), -1);
    }
}
