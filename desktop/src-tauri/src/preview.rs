//! Read-only previews for the file lists: pictures as data URLs and the start
//! of text files. Nothing is written, and large files are not read.

use serde::Serialize;
use std::io::Read;
use std::path::Path;

const MAX_IMAGE_BYTES: u64 = 25 * 1024 * 1024;
const MAX_TEXT_BYTES: usize = 64 * 1024;

#[derive(Serialize, Debug, PartialEq)]
#[serde(tag = "kind", rename_all = "camelCase")]
pub enum Preview {
    Image { data_url: String },
    Text { text: String, truncated: bool },
    /// No preview for this type, or the file is too big.
    None { reason: String },
}

fn image_mime(ext: &str) -> Option<&'static str> {
    Some(match ext {
        "jpg" | "jpeg" | "jfif" => "image/jpeg",
        "png" => "image/png",
        "gif" => "image/gif",
        "webp" => "image/webp",
        "bmp" => "image/bmp",
        "svg" => "image/svg+xml",
        "ico" => "image/x-icon",
        "avif" => "image/avif",
        _ => return None,
    })
}

/// Plain-text types. `.ts` is left out: it is just as often a video file.
fn is_text(ext: &str) -> bool {
    matches!(
        ext,
        "txt" | "log" | "md" | "csv" | "tsv" | "json" | "xml" | "yaml" | "yml" | "ini" | "cfg" | "conf" | "toml"
            | "html" | "htm" | "css" | "js" | "tsx" | "jsx" | "py" | "rs" | "java" | "kt" | "c" | "h"
            | "cpp" | "cs" | "go" | "sql" | "sh" | "ps1" | "bat" | "srt"
    )
}

pub fn preview(path: &Path) -> Preview {
    let ext = path.extension().map(|e| e.to_string_lossy().to_lowercase()).unwrap_or_default();
    let meta = match std::fs::metadata(path) {
        Ok(m) if m.is_file() => m,
        _ => return Preview::None { reason: "The file is no longer there.".into() },
    };
    if let Some(mime) = image_mime(&ext) {
        if meta.len() > MAX_IMAGE_BYTES {
            return Preview::None { reason: "This picture is too big to preview here.".into() };
        }
        return match std::fs::read(path) {
            Ok(bytes) => {
                let mime = sniff_image(&bytes).unwrap_or(mime);
                Preview::Image { data_url: format!("data:{mime};base64,{}", base64(&bytes)) }
            }
            Err(e) => Preview::None { reason: e.to_string() },
        };
    }
    if is_text(&ext) {
        let mut buf = Vec::with_capacity(MAX_TEXT_BYTES.min(meta.len() as usize));
        if let Err(e) = std::fs::File::open(path).and_then(|f| f.take(MAX_TEXT_BYTES as u64).read_to_end(&mut buf)) {
            return Preview::None { reason: e.to_string() };
        }
        return Preview::Text { text: String::from_utf8_lossy(&buf).into_owned(), truncated: meta.len() > MAX_TEXT_BYTES as u64 };
    }
    Preview::None { reason: "There's no preview for this type of file.".into() }
}

/// The real picture type from the first bytes; files are often renamed.
fn sniff_image(bytes: &[u8]) -> Option<&'static str> {
    Some(match bytes {
        [0x89, b'P', b'N', b'G', ..] => "image/png",
        [0xFF, 0xD8, 0xFF, ..] => "image/jpeg",
        [b'G', b'I', b'F', b'8', ..] => "image/gif",
        [b'R', b'I', b'F', b'F', _, _, _, _, b'W', b'E', b'B', b'P', ..] => "image/webp",
        [b'B', b'M', ..] => "image/bmp",
        _ => return None,
    })
}

/// Standard base64 with padding.
pub fn base64(data: &[u8]) -> String {
    const T: &[u8; 64] = b"ABCDEFGHIJKLMNOPQRSTUVWXYZabcdefghijklmnopqrstuvwxyz0123456789+/";
    let mut out = String::with_capacity(data.len().div_ceil(3) * 4);
    for chunk in data.chunks(3) {
        let b = [chunk[0], *chunk.get(1).unwrap_or(&0), *chunk.get(2).unwrap_or(&0)];
        let n = (b[0] as u32) << 16 | (b[1] as u32) << 8 | b[2] as u32;
        out.push(T[(n >> 18) as usize & 63] as char);
        out.push(T[(n >> 12) as usize & 63] as char);
        out.push(if chunk.len() > 1 { T[(n >> 6) as usize & 63] as char } else { '=' });
        out.push(if chunk.len() > 2 { T[n as usize & 63] as char } else { '=' });
    }
    out
}

#[cfg(test)]
mod tests {
    use super::*;

    fn tmp(name: &str) -> std::path::PathBuf {
        let dir = std::path::absolute("test-tmp/preview").unwrap();
        std::fs::create_dir_all(&dir).unwrap();
        dir.join(name)
    }

    #[test]
    fn base64_matches_the_rfc_examples() {
        for (input, want) in [("", ""), ("f", "Zg=="), ("fo", "Zm8="), ("foo", "Zm9v"), ("foob", "Zm9vYg=="), ("fooba", "Zm9vYmE="), ("foobar", "Zm9vYmFy")] {
            assert_eq!(base64(input.as_bytes()), want);
        }
    }

    #[test]
    fn pictures_become_data_urls() {
        let p = tmp("dot.PNG");
        std::fs::write(&p, [0x89, b'P', b'N', b'G']).unwrap();
        assert_eq!(preview(&p), Preview::Image { data_url: "data:image/png;base64,iVBORw==".into() });
    }

    #[test]
    fn the_type_comes_from_the_contents_when_known() {
        let p = tmp("renamed.jpg");
        std::fs::write(&p, [0x89, b'P', b'N', b'G']).unwrap();
        match preview(&p) {
            Preview::Image { data_url } => assert!(data_url.starts_with("data:image/png;")),
            other => panic!("{other:?}"),
        }
    }

    #[test]
    fn text_is_cut_at_the_limit() {
        let p = tmp("big.log");
        std::fs::write(&p, "a".repeat(MAX_TEXT_BYTES + 10)).unwrap();
        match preview(&p) {
            Preview::Text { text, truncated } => {
                assert_eq!(text.len(), MAX_TEXT_BYTES);
                assert!(truncated);
            }
            other => panic!("{other:?}"),
        }
    }

    #[test]
    fn other_types_and_missing_files_have_no_preview() {
        let p = tmp("setup.exe");
        std::fs::write(&p, b"MZ").unwrap();
        assert!(matches!(preview(&p), Preview::None { .. }));
        assert!(matches!(preview(&tmp("gone.png")), Preview::None { .. }));
    }
}
