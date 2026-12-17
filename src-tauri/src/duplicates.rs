//! Finds files with identical contents in three passes, each cheaper than the
//! next: same size, then same first 64 KB, then same full BLAKE3 hash.

use crate::scanner::FileRec;
use std::collections::HashMap;
use std::fs::File;
use std::io::{BufReader, Read};
use std::sync::atomic::{AtomicBool, Ordering};

fn partial_hash(path: &str) -> Option<[u8; 32]> {
    let mut f = File::open(path).ok()?;
    let mut buf = vec![0u8; 64 * 1024];
    let n = f.read(&mut buf).ok()?;
    Some(*blake3::hash(&buf[..n]).as_bytes())
}

fn full_hash(path: &str, cancel: &AtomicBool) -> Option<[u8; 32]> {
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
    }
    Some(*hasher.finalize().as_bytes())
}

/// Returns groups of identical files (each group has 2+ entries).
pub fn find(
    files: &[FileRec],
    cancel: &AtomicBool,
    mut progress: impl FnMut(u64, u64),
) -> Vec<Vec<FileRec>> {
    let mut by_size: HashMap<u64, Vec<&FileRec>> = HashMap::new();
    for f in files {
        by_size.entry(f.size).or_default().push(f);
    }
    let size_groups: Vec<Vec<&FileRec>> = by_size.into_values().filter(|g| g.len() > 1).collect();
    let total_bytes: u64 = size_groups.iter().flatten().map(|f| f.size).sum();
    let mut done_bytes = 0u64;
    let mut out = vec![];

    for group in size_groups {
        if cancel.load(Ordering::Relaxed) {
            break;
        }
        let mut by_partial: HashMap<[u8; 32], Vec<&FileRec>> = HashMap::new();
        for f in &group {
            if let Some(h) = partial_hash(&f.path) {
                by_partial.entry(h).or_default().push(f);
            }
        }
        for sub in by_partial.into_values().filter(|g| g.len() > 1) {
            let mut by_full: HashMap<[u8; 32], Vec<FileRec>> = HashMap::new();
            for f in sub {
                if let Some(h) = full_hash(&f.path, cancel) {
                    by_full.entry(h).or_default().push((*f).clone());
                }
            }
            out.extend(by_full.into_values().filter(|g| g.len() > 1));
        }
        done_bytes += group.iter().map(|f| f.size).sum::<u64>();
        progress(done_bytes, total_bytes);
    }
    // Biggest wasted space first.
    out.sort_by_key(|g| std::cmp::Reverse(g[0].size * (g.len() as u64 - 1)));
    out
}
