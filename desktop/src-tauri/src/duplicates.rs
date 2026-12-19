//! Finds files with identical contents in three passes, each cheaper than the
//! next: same size, then same first 64 KB, then same full BLAKE3 hash.
//!
//! Files are hashed on a few threads at once, and hashes are remembered by
//! path, size and modified time, so searching again only reads new or
//! changed files.

use crate::scanner::FileRec;
use serde::{Deserialize, Serialize};
use std::collections::HashMap;
use std::fs::File;
use std::io::{BufReader, Read};
use std::path::Path;
use std::sync::atomic::{AtomicBool, AtomicU64, AtomicUsize, Ordering};
use std::time::Duration;

const PARTIAL_BYTES: usize = 64 * 1024;
const CACHE_FILE: &str = "hash-cache.json";

#[derive(Serialize, Deserialize, Clone, Default, Debug, PartialEq)]
pub struct Cached {
    size: u64,
    modified: i64,
    partial: Option<String>,
    full: Option<String>,
}

/// Hashes of files seen before, keyed by lower-case path. Stale entries are
/// ignored (size or modified time changed) and dropped on save.
#[derive(Default)]
pub struct HashCache {
    map: HashMap<String, Cached>,
}

impl HashCache {
    pub fn load(dir: &Path) -> Self {
        let map = std::fs::read_to_string(dir.join(CACHE_FILE))
            .ok()
            .and_then(|s| serde_json::from_str(&s).ok())
            .unwrap_or_default();
        HashCache { map }
    }

    /// Keeps only files that are still in `files`, so the cache can't grow forever.
    pub fn save(&mut self, dir: &Path, files: &[FileRec]) {
        let live: std::collections::HashSet<String> = files.iter().map(|f| f.path.to_lowercase()).collect();
        self.map.retain(|k, _| live.contains(k));
        if std::fs::create_dir_all(dir).is_ok() {
            if let Ok(json) = serde_json::to_string(&self.map) {
                let _ = std::fs::write(dir.join(CACHE_FILE), json);
            }
        }
    }

    fn entry(&self, f: &FileRec) -> Option<&Cached> {
        self.map.get(&f.path.to_lowercase()).filter(|c| c.size == f.size && c.modified == f.modified)
    }

    fn put(&mut self, f: &FileRec, partial: Option<String>, full: Option<String>) {
        let e = self.map.entry(f.path.to_lowercase()).or_default();
        if e.size != f.size || e.modified != f.modified {
            *e = Cached { size: f.size, modified: f.modified, partial: None, full: None };
        }
        if partial.is_some() {
            e.partial = partial;
        }
        if full.is_some() {
            e.full = full;
        }
    }
}

fn hex(h: blake3::Hash) -> String {
    h.to_hex().to_string()
}

fn partial_hash(path: &str) -> Option<String> {
    let mut f = File::open(path).ok()?;
    let mut buf = vec![0u8; PARTIAL_BYTES];
    let mut n = 0;
    // read() may return less than asked; fill the buffer or reach the end.
    while n < PARTIAL_BYTES {
        match f.read(&mut buf[n..]).ok()? {
            0 => break,
            k => n += k,
        }
    }
    Some(hex(blake3::hash(&buf[..n])))
}

fn full_hash(path: &str, cancel: &AtomicBool, done: &AtomicU64) -> Option<String> {
    let f = File::open(path).ok()?;
    let mut reader = BufReader::with_capacity(1 << 20, f);
    let mut hasher = blake3::Hasher::new();
    let mut buf = vec![0u8; 1 << 20];
    loop {
        if cancel.load(Ordering::Relaxed) {
            return None;
        }
        let n = reader.read(&mut buf).ok()?;
        if n == 0 {
            break;
        }
        hasher.update(&buf[..n]);
        done.fetch_add(n as u64, Ordering::Relaxed);
    }
    Some(hex(hasher.finalize()))
}

/// Runs `work` over `items` on a few threads; calls `tick` on this thread
/// about ten times a second until all are done.
fn par_map<T: Sync, R: Send>(items: &[T], work: impl Fn(&T) -> R + Sync, mut tick: impl FnMut()) -> Vec<R> {
    if items.is_empty() {
        return vec![];
    }
    let threads = std::thread::available_parallelism().map_or(4, |n| n.get()).clamp(2, 4);
    let next = AtomicUsize::new(0);
    let mut results: Vec<Option<R>> = (0..items.len()).map(|_| None).collect();
    std::thread::scope(|scope| {
        let handles: Vec<_> = (0..threads)
            .map(|_| {
                scope.spawn(|| {
                    let mut mine = vec![];
                    loop {
                        let i = next.fetch_add(1, Ordering::Relaxed);
                        if i >= items.len() {
                            return mine;
                        }
                        mine.push((i, work(&items[i])));
                    }
                })
            })
            .collect();
        while !handles.iter().all(|h| h.is_finished()) {
            tick();
            std::thread::sleep(Duration::from_millis(100));
        }
        for h in handles {
            for (i, r) in h.join().unwrap_or_default() {
                results[i] = Some(r);
            }
        }
    });
    results.into_iter().map(|r| r.expect("every item was processed")).collect()
}

/// Returns groups of identical files (each group has 2+ entries).
pub fn find(files: &[FileRec], cancel: &AtomicBool, progress: impl FnMut(u64, u64)) -> Vec<Vec<FileRec>> {
    find_cached(files, &mut HashCache::default(), cancel, progress)
}

/// Like [find], reusing and filling `cache`.
pub fn find_cached(
    files: &[FileRec],
    cache: &mut HashCache,
    cancel: &AtomicBool,
    mut progress: impl FnMut(u64, u64),
) -> Vec<Vec<FileRec>> {
    // Pass 1: same size.
    let mut by_size: HashMap<u64, Vec<&FileRec>> = HashMap::new();
    for f in files {
        by_size.entry(f.size).or_default().push(f);
    }
    let same_size: Vec<&FileRec> = by_size.into_values().filter(|g| g.len() > 1).flatten().collect();
    let total_bytes: u64 = same_size.iter().map(|f| f.size).sum();
    let done = AtomicU64::new(0);

    // Pass 2: same first 64 KB.
    let need: Vec<&FileRec> =
        same_size.iter().copied().filter(|f| cache.entry(f).and_then(|c| c.partial.as_ref()).is_none()).collect();
    let hashed = par_map(&need, |f| if cancel.load(Ordering::Relaxed) { None } else { partial_hash(&f.path) }, || {});
    for (f, h) in need.iter().zip(hashed) {
        if h.is_some() {
            cache.put(f, h, None);
        }
    }
    let mut by_partial: HashMap<(u64, String), Vec<&FileRec>> = HashMap::new();
    for f in &same_size {
        if let Some(h) = cache.entry(f).and_then(|c| c.partial.clone()) {
            by_partial.entry((f.size, h)).or_default().push(f);
        }
    }
    let candidates: Vec<&FileRec> = by_partial.into_values().filter(|g| g.len() > 1).flatten().collect();
    // Files that can't be duplicates, or whose full hash is known, count as done.
    let need: Vec<&FileRec> =
        candidates.iter().copied().filter(|f| cache.entry(f).and_then(|c| c.full.as_ref()).is_none()).collect();
    let need_bytes: u64 = need.iter().map(|f| f.size).sum();
    done.store(total_bytes - need_bytes, Ordering::Relaxed);
    progress(done.load(Ordering::Relaxed), total_bytes);

    // Pass 3: same full hash.
    let hashed = par_map(&need, |f| full_hash(&f.path, cancel, &done), || progress(done.load(Ordering::Relaxed), total_bytes));
    for (f, h) in need.iter().zip(hashed) {
        if h.is_some() {
            cache.put(f, None, h);
        }
    }
    if cancel.load(Ordering::Relaxed) {
        return vec![];
    }
    progress(total_bytes, total_bytes);

    let mut by_full: HashMap<(u64, String), Vec<FileRec>> = HashMap::new();
    for f in candidates {
        if let Some(h) = cache.entry(f).and_then(|c| c.full.clone()) {
            by_full.entry((f.size, h)).or_default().push(f.clone());
        }
    }
    let mut out: Vec<Vec<FileRec>> = by_full.into_values().filter(|g| g.len() > 1).collect();
    for g in &mut out {
        g.sort_by(|a, b| a.path.cmp(&b.path));
    }
    // Biggest wasted space first.
    out.sort_by_key(|g| std::cmp::Reverse(g[0].size * (g.len() as u64 - 1)));
    out
}

#[cfg(test)]
mod tests {
    use super::*;

    fn rec(path: &Path, modified: i64) -> FileRec {
        FileRec {
            path: path.to_string_lossy().to_string(),
            size: std::fs::metadata(path).unwrap().len(),
            modified,
            accessed: 0,
            category: 8,
            dir: 0,
        }
    }

    const NAMES: [&str; 5] = ["a.bin", "b.bin", "c.bin", "d.bin", "e.bin"];

    fn files(name: &str) -> (std::path::PathBuf, Vec<FileRec>) {
        let dir = std::path::absolute(format!("test-tmp/dups-{name}")).unwrap();
        let _ = std::fs::remove_dir_all(&dir);
        std::fs::create_dir_all(&dir).unwrap();
        let big = vec![7u8; 200_000];
        let mut late_diff = big.clone();
        *late_diff.last_mut().unwrap() = 8; // differs only after the first 64 KB
        let contents = [&big, &big, &big, &late_diff, &vec![1u8; 10]];
        for (n, data) in NAMES.iter().zip(contents) {
            std::fs::write(dir.join(n), data).unwrap();
        }
        let recs = NAMES.iter().map(|n| rec(&dir.join(n), 1)).collect();
        (dir, recs)
    }

    fn names(g: &[FileRec]) -> Vec<String> {
        g.iter().map(|f| Path::new(&f.path).file_name().unwrap().to_string_lossy().to_string()).collect()
    }

    #[test]
    fn finds_identical_files_but_not_ones_that_differ_late() {
        let (_, recs) = files("find");
        let groups = find(&recs, &AtomicBool::new(false), |_, _| {});
        assert_eq!(groups.len(), 1);
        assert_eq!(names(&groups[0]), ["a.bin", "b.bin", "c.bin"]);
    }

    #[test]
    fn cached_hashes_are_reused_until_the_file_changes() {
        let (dir, mut recs) = files("cache");
        let mut cache = HashCache::default();
        find_cached(&recs, &mut cache, &AtomicBool::new(false), |_, _| {});
        cache.save(&dir, &recs);
        let mut cache = HashCache::load(&dir);
        assert!(cache.entry(&recs[0]).and_then(|c| c.full.clone()).is_some(), "full hash remembered");

        // Same name and size, new contents and time: the old hash must not be used.
        std::fs::write(dir.join("b.bin"), vec![9u8; 200_000]).unwrap();
        recs[1].modified = 2;
        let groups = find_cached(&recs, &mut cache, &AtomicBool::new(false), |_, _| {});
        assert_eq!(names(&groups[0]), ["a.bin", "c.bin"]);
    }

    #[test]
    fn progress_ends_at_the_total() {
        let (_, recs) = files("progress");
        let mut last = (0, 1);
        find(&recs, &AtomicBool::new(false), |d, t| last = (d, t));
        assert_eq!(last, (4 * 200_000, 4 * 200_000));
    }

    #[test]
    fn saving_drops_files_that_are_gone() {
        let (dir, recs) = files("prune");
        let mut cache = HashCache::default();
        find_cached(&recs, &mut cache, &AtomicBool::new(false), |_, _| {});
        cache.save(&dir, &recs[..2]);
        assert_eq!(HashCache::load(&dir).map.len(), 2);
    }
}
