//! Talks to Declutter on a phone over the local network: the phone's
//! "Connect to PC" screen runs a small HTTPS server. Its certificate is
//! self-signed, so it's checked against the pairing code the phone shows (the
//! first time) or the fingerprint remembered from then on.

use rustls::client::danger::{HandshakeSignatureValid, ServerCertVerified, ServerCertVerifier};
use rustls::crypto::CryptoProvider;
use rustls::pki_types::{CertificateDer, ServerName, UnixTime};
use rustls::{DigitallySignedStruct, SignatureScheme};
use serde::{Deserialize, Serialize};
use sha2::{Digest, Sha256};
use std::hash::{BuildHasher, Hasher};
use std::io::{Read, Write};
use std::path::{Path, PathBuf};
use std::sync::atomic::{AtomicBool, Ordering};
use std::sync::{Arc, Mutex};
use std::time::Duration;

pub const SERVICE_TYPE: &str = "_declutter._tcp.local.";
const PAIR_TIMEOUT: Duration = Duration::from_secs(100);

/// Crockford's base32, as on the phone: no I, L, O or U.
const ALPHABET: &[u8; 32] = b"0123456789ABCDEFGHJKMNPQRSTVWXYZ";

/// The code the phone shows for a certificate fingerprint, e.g. "K7QF2-MXD9P".
pub fn pairing_code(fingerprint: &[u8]) -> String {
    let mut bits = 0u64;
    for b in &fingerprint[..7] {
        bits = (bits << 8) | *b as u64; // 56 bits
    }
    let chars: Vec<char> = (0..10).map(|i| ALPHABET[((bits >> (51 - 5 * i)) & 31) as usize] as char).collect();
    format!("{}-{}", chars[..5].iter().collect::<String>(), chars[5..].iter().collect::<String>())
}

/// What the user typed, in the phone's form: upper case, no spaces, and the
/// letters people mix up read as the digits they look like.
pub fn normalize_code(typed: &str) -> Option<String> {
    let s: String = typed
        .chars()
        .filter(|c| c.is_ascii_alphanumeric())
        .map(|c| match c.to_ascii_uppercase() {
            'O' => '0',
            'I' | 'L' => '1',
            c => c,
        })
        .collect();
    (s.len() == 10 && s.bytes().all(|b| ALPHABET.contains(&b))).then(|| format!("{}-{}", &s[..5], &s[5..]))
}

#[derive(Serialize, Deserialize, Clone, Debug, PartialEq)]
#[serde(rename_all = "camelCase")]
pub struct KnownPhone {
    pub name: String,
    /// SHA-256 of the phone's certificate, hex.
    pub fingerprint: String,
    /// Last address that worked, "ip:port".
    pub addr: String,
}

/// Which certificates to accept.
#[derive(Debug, Clone)]
enum Expect {
    Code(String),
    Known(Vec<[u8; 32]>),
}

#[derive(Debug)]
struct PinnedVerifier {
    expect: Expect,
    seen: Arc<Mutex<Option<[u8; 32]>>>,
    provider: Arc<CryptoProvider>,
}

impl ServerCertVerifier for PinnedVerifier {
    fn verify_server_cert(
        &self,
        end_entity: &CertificateDer<'_>,
        _intermediates: &[CertificateDer<'_>],
        _server_name: &ServerName<'_>,
        _ocsp: &[u8],
        _now: UnixTime,
    ) -> Result<ServerCertVerified, rustls::Error> {
        let fp: [u8; 32] = Sha256::digest(end_entity.as_ref()).into();
        let ok = match &self.expect {
            Expect::Code(code) => pairing_code(&fp) == *code,
            Expect::Known(fps) => fps.contains(&fp),
        };
        if !ok {
            return Err(rustls::Error::General("not the expected phone".into()));
        }
        *self.seen.lock().unwrap() = Some(fp);
        Ok(ServerCertVerified::assertion())
    }

    fn verify_tls12_signature(
        &self,
        message: &[u8],
        cert: &CertificateDer<'_>,
        dss: &DigitallySignedStruct,
    ) -> Result<HandshakeSignatureValid, rustls::Error> {
        rustls::crypto::verify_tls12_signature(message, cert, dss, &self.provider.signature_verification_algorithms)
    }

    fn verify_tls13_signature(
        &self,
        message: &[u8],
        cert: &CertificateDer<'_>,
        dss: &DigitallySignedStruct,
    ) -> Result<HandshakeSignatureValid, rustls::Error> {
        rustls::crypto::verify_tls13_signature(message, cert, dss, &self.provider.signature_verification_algorithms)
    }

    fn supported_verify_schemes(&self) -> Vec<SignatureScheme> {
        self.provider.signature_verification_algorithms.supported_schemes()
    }
}

fn agent(expect: Expect) -> Result<(ureq::Agent, Arc<Mutex<Option<[u8; 32]>>>), String> {
    // ring is deprecated only for lacking post-quantum key exchange; the
    // alternative (aws-lc-rs) needs CMake and NASM to build on Windows.
    #[allow(deprecated)]
    let provider = Arc::new(rustls::crypto::ring::default_provider());
    let seen = Arc::new(Mutex::new(None));
    let verifier = PinnedVerifier { expect, seen: seen.clone(), provider: provider.clone() };
    let config = rustls::ClientConfig::builder_with_provider(provider)
        .with_safe_default_protocol_versions()
        .map_err(|e| e.to_string())?
        .dangerous()
        .with_custom_certificate_verifier(Arc::new(verifier))
        .with_no_client_auth();
    let agent = ureq::AgentBuilder::new()
        .tls_config(Arc::new(config))
        .timeout_connect(Duration::from_secs(5))
        .timeout_read(Duration::from_secs(30))
        .timeout_write(Duration::from_secs(30))
        .build();
    Ok((agent, seen))
}

/// A phone the user allowed this PC to use.
pub struct Session {
    pub name: String,
    base: String,
    token: String,
    agent: ureq::Agent,
}

#[derive(Serialize, Deserialize, Debug)]
#[serde(rename_all = "camelCase")]
pub struct Storage {
    pub total: u64,
    pub free: u64,
}

#[derive(Serialize, Deserialize, Debug, Clone)]
#[serde(rename_all = "camelCase")]
pub struct MediaItem {
    pub id: String,
    pub name: String,
    pub folder: String,
    pub size: u64,
    pub modified: i64,
    pub kind: String,
}

#[derive(Deserialize)]
struct Hello {
    app: String,
    name: String,
}

#[derive(Deserialize)]
struct ErrorBody {
    error: String,
}

/// Turns an HTTP failure into something a person can act on.
fn explain(e: ureq::Error) -> String {
    match e {
        ureq::Error::Status(_, resp) => resp.into_json::<ErrorBody>().map(|b| b.error).unwrap_or_else(|_| "The phone said no".into()),
        ureq::Error::Transport(t) => {
            let text = t.to_string();
            if text.contains("not the expected phone") {
                "That pairing code belongs to a different phone, or was typed wrong.".into()
            } else if text.contains("onnection refused") || text.contains("timed out") || text.contains("Dns") {
                "Couldn't reach the phone. Is Connect to PC open on it, and are both on the same Wi-Fi?".into()
            } else {
                format!("Connection problem: {text}")
            }
        }
    }
}

/// A random four-digit number to compare on both screens.
fn check_number() -> String {
    let mut h = std::collections::hash_map::RandomState::new().build_hasher();
    h.write_u128(std::time::SystemTime::now().duration_since(std::time::UNIX_EPOCH).unwrap_or_default().as_nanos());
    format!("{:04}", h.finish() % 10_000)
}

/// Connects to the phone at `addr`. With a `code`, any phone showing that code
/// is accepted; without one, only phones paired before. `on_check` gets the
/// number to show while the phone asks its user to allow this PC.
pub fn connect(
    addr: &str,
    code: Option<&str>,
    known: &[KnownPhone],
    pc_name: &str,
    on_check: impl FnOnce(&str),
) -> Result<(Session, KnownPhone), String> {
    let expect = match code {
        Some(c) => Expect::Code(normalize_code(c).ok_or("A pairing code has 10 letters and digits, like K7QF2-MXD9P.")?),
        None => {
            let fps: Vec<[u8; 32]> = known.iter().filter_map(|k| hex32(&k.fingerprint)).collect();
            if fps.is_empty() {
                return Err("Enter the pairing code shown on the phone.".into());
            }
            Expect::Known(fps)
        }
    };
    let base = format!("https://{}", addr.trim());
    let (agent, seen) = agent(expect)?;
    let hello: Hello = agent.get(&format!("{base}/hello")).call().map_err(explain)?.into_json().map_err(|e| e.to_string())?;
    if hello.app != "declutter" {
        return Err("That isn't Declutter on a phone.".into());
    }
    let fingerprint = seen.lock().unwrap().map(hex).ok_or("The phone's identity wasn't checked")?;

    let check = check_number();
    on_check(&check);
    #[derive(Deserialize)]
    struct Pair {
        token: String,
    }
    let pair: Pair = agent
        .post(&format!("{base}/pair"))
        .timeout(PAIR_TIMEOUT)
        .send_json(serde_json::json!({ "name": pc_name, "check": check }))
        .map_err(explain)?
        .into_json()
        .map_err(|e| e.to_string())?;
    let session = Session { name: hello.name.clone(), base, token: pair.token, agent };
    Ok((session, KnownPhone { name: hello.name, fingerprint, addr: addr.trim().to_string() }))
}

impl Session {
    fn get(&self, path: &str) -> Result<ureq::Response, String> {
        self.agent.get(&format!("{}{path}", self.base)).set("Authorization", &format!("Bearer {}", self.token)).call().map_err(explain)
    }

    pub fn storage(&self) -> Result<Storage, String> {
        self.get("/storage")?.into_json().map_err(|e| e.to_string())
    }

    pub fn media(&self) -> Result<Vec<MediaItem>, String> {
        self.get("/media")?.into_json().map_err(|e| e.to_string())
    }

    pub fn thumb(&self, id: &str) -> Result<Vec<u8>, String> {
        let mut out = vec![];
        self.get(&format!("/thumb?id={}", url_part(id)))?.into_reader().take(2 * 1024 * 1024).read_to_end(&mut out).map_err(|e| e.to_string())?;
        Ok(out)
    }

    /// Copies one item into `folder`, under a name that doesn't clash with an
    /// existing file. Returns the new file and its SHA-256.
    pub fn download(&self, item: &MediaItem, folder: &Path, cancel: &AtomicBool, mut progress: impl FnMut(u64)) -> Result<(PathBuf, String), String> {
        std::fs::create_dir_all(folder).map_err(|e| e.to_string())?;
        let target = free_name(folder, &safe_file_name(&item.name));
        let part = target.with_file_name(format!("{}.part", target.file_name().unwrap().to_string_lossy()));
        let result = (|| {
            let mut reader = self.get(&format!("/file?id={}", url_part(&item.id)))?.into_reader();
            let mut file = std::fs::File::create(&part).map_err(|e| e.to_string())?;
            let mut hasher = Sha256::new();
            let mut buf = vec![0u8; 256 * 1024];
            let mut total = 0u64;
            loop {
                if cancel.load(Ordering::Relaxed) {
                    return Err("Stopped".to_string());
                }
                let n = reader.read(&mut buf).map_err(|e| e.to_string())?;
                if n == 0 {
                    break;
                }
                file.write_all(&buf[..n]).map_err(|e| e.to_string())?;
                hasher.update(&buf[..n]);
                total += n as u64;
                progress(n as u64);
            }
            file.sync_all().map_err(|e| e.to_string())?;
            if total != item.size {
                return Err(format!("Only {total} of {} bytes arrived", item.size));
            }
            Ok(hex(hasher.finalize().into()))
        })();
        match result {
            Ok(sha) => {
                std::fs::rename(&part, &target).map_err(|e| e.to_string())?;
                Ok((target, sha))
            }
            Err(e) => {
                let _ = std::fs::remove_file(&part);
                Err(e)
            }
        }
    }

    /// Asks the phone to move the item to its trash. The phone checks the
    /// file still has this SHA-256 first. Returns the bytes freed.
    pub fn trash(&self, id: &str, sha256: &str) -> Result<u64, String> {
        #[derive(Deserialize)]
        struct Freed {
            freed: u64,
        }
        let r: Freed = self
            .agent
            .post(&format!("{}/trash", self.base))
            .set("Authorization", &format!("Bearer {}", self.token))
            .send_json(serde_json::json!({ "id": id, "sha256": sha256 }))
            .map_err(explain)?
            .into_json()
            .map_err(|e| e.to_string())?;
        Ok(r.freed)
    }
}

#[derive(Serialize, Clone, Debug)]
#[serde(rename_all = "camelCase")]
pub struct FoundPhone {
    pub name: String,
    pub addr: String,
}

/// Phones with Connect to PC open on this network, found for `wait`.
pub fn find(wait: Duration) -> Vec<FoundPhone> {
    let Ok(daemon) = mdns_sd::ServiceDaemon::new() else { return vec![] };
    let Ok(rx) = daemon.browse(SERVICE_TYPE) else { return vec![] };
    let deadline = std::time::Instant::now() + wait;
    let mut out: Vec<FoundPhone> = vec![];
    while let Some(left) = deadline.checked_duration_since(std::time::Instant::now()) {
        match rx.recv_timeout(left) {
            Ok(mdns_sd::ServiceEvent::ServiceResolved(info)) => {
                let name = info.get_fullname().trim_end_matches(SERVICE_TYPE).trim_end_matches('.').trim_start_matches("Declutter on ").to_string();
                if let Some(ip) = info.get_addresses().iter().find(|a| a.is_ipv4()) {
                    let addr = format!("{ip}:{}", info.get_port());
                    if !out.iter().any(|f| f.addr == addr) {
                        out.push(FoundPhone { name, addr });
                    }
                }
            }
            Ok(_) => {}
            Err(_) => break,
        }
    }
    let _ = daemon.shutdown();
    out
}

fn hex(bytes: [u8; 32]) -> String {
    bytes.iter().map(|b| format!("{b:02x}")).collect()
}

fn hex32(s: &str) -> Option<[u8; 32]> {
    if s.len() != 64 {
        return None;
    }
    let mut out = [0u8; 32];
    for (i, o) in out.iter_mut().enumerate() {
        *o = u8::from_str_radix(&s[2 * i..2 * i + 2], 16).ok()?;
    }
    Some(out)
}

fn url_part(s: &str) -> String {
    s.bytes().map(|b| if b.is_ascii_alphanumeric() { (b as char).to_string() } else { format!("%{b:02X}") }).collect()
}

/// A Windows-safe file name from the phone's: no path parts or reserved characters.
pub fn safe_file_name(name: &str) -> String {
    let cleaned: String = name.chars().map(|c| if "<>:\"/\\|?*".contains(c) || c.is_control() { '_' } else { c }).collect();
    let cleaned = cleaned.trim().trim_matches('.').to_string();
    if cleaned.is_empty() { "file".into() } else { cleaned }
}

/// `folder/name`, or `folder/name (2).ext` and so on if that's taken.
fn free_name(folder: &Path, name: &str) -> PathBuf {
    let first = folder.join(name);
    if !first.exists() {
        return first;
    }
    let p = Path::new(name);
    let stem = p.file_stem().map(|s| s.to_string_lossy().to_string()).unwrap_or_default();
    let ext = p.extension().map(|e| format!(".{}", e.to_string_lossy())).unwrap_or_default();
    (2..).map(|i| folder.join(format!("{stem} ({i}){ext}"))).find(|p| !p.exists()).unwrap()
}

#[cfg(test)]
mod tests {
    use super::*;

    /// The phone has the same cases: both sides must agree on the code.
    #[test]
    fn pairing_code_matches_the_phones() {
        let counting: Vec<u8> = (0..32).collect();
        assert_eq!(pairing_code(&counting), "000G4-0R40M");
        assert_eq!(pairing_code(&[0xff; 32]), "ZZZZZ-ZZZZZ");
        let mut fp = [0u8; 32];
        fp[..8].copy_from_slice(&[0x6c, 0x5e, 0xe0, 0xc3, 0xe1, 0xfc, 0x13, 0x59]);
        assert_eq!(pairing_code(&fp), "DHFE1-GZ1ZG");
    }

    #[test]
    fn typed_codes_are_forgiving() {
        assert_eq!(normalize_code("dhfe1 gz1zg").as_deref(), Some("DHFE1-GZ1ZG"));
        assert_eq!(normalize_code("DHFEl-GZIZG").as_deref(), Some("DHFE1-GZ1ZG"), "l and I read as 1");
        assert_eq!(normalize_code("o00g4-0r40m").as_deref(), Some("000G4-0R40M"), "O reads as 0");
        assert_eq!(normalize_code("DHFE1-GZ1Z"), None, "too short");
        assert_eq!(normalize_code("DHFE1-GZ1ZU"), None, "U isn't used");
    }

    #[test]
    fn file_names_from_the_phone_are_made_safe() {
        assert_eq!(safe_file_name("..\\..\\Windows\\evil.exe"), "_.._Windows_evil.exe");
        assert_eq!(safe_file_name("a/b:c?.jpg"), "a_b_c_.jpg");
        assert_eq!(safe_file_name("..."), "file");
        assert_eq!(safe_file_name("VID_2024.mp4"), "VID_2024.mp4");
    }

    #[test]
    fn never_overwrites_a_file() {
        let dir = std::env::temp_dir().join(format!("declutter-phone-{}", std::process::id()));
        std::fs::create_dir_all(&dir).unwrap();
        std::fs::write(dir.join("a.jpg"), b"x").unwrap();
        std::fs::write(dir.join("a (2).jpg"), b"x").unwrap();
        assert_eq!(free_name(&dir, "a.jpg"), dir.join("a (3).jpg"));
        assert_eq!(free_name(&dir, "b.jpg"), dir.join("b.jpg"));
        std::fs::remove_dir_all(dir).unwrap();
    }

    #[test]
    fn fingerprints_round_trip() {
        let fp: [u8; 32] = Sha256::digest(b"cert").into();
        assert_eq!(hex32(&hex(fp)), Some(fp));
        assert_eq!(hex32("zz"), None);
        assert_eq!(url_part("v12"), "v12");
        assert_eq!(url_part("a b&c"), "a%20b%26c");
    }

    /// Talks to a real phone: set DECLUTTER_PHONE_ADDR (and DECLUTTER_PHONE_CODE
    /// the first time), open Connect to PC on the phone and tap Allow. With
    /// DECLUTTER_PHONE_MOVE=1 it also moves the smallest photo to the phone's trash.
    #[test]
    #[ignore = "needs a phone with Connect to PC open; run with -- --ignored --nocapture"]
    fn live_phone_round_trip() {
        let Ok(addr) = std::env::var("DECLUTTER_PHONE_ADDR") else { return };
        let code = std::env::var("DECLUTTER_PHONE_CODE").ok();
        let (s, known) = connect(&addr, code.as_deref(), &[], "Declutter test", |check| println!("CHECK {check}")).expect("connect");
        println!("connected to {} ({})", s.name, &known.fingerprint[..16]);
        let st = s.storage().expect("storage");
        println!("storage: {} MB free of {} MB", st.free >> 20, st.total >> 20);
        let media = s.media().expect("media");
        println!("{} items; first: {:?}", media.len(), media.first().map(|m| (&m.name, m.size, &m.kind)));
        let Some(item) = media.iter().filter(|m| m.kind == "photo").min_by_key(|m| m.size).cloned() else { return };
        let thumb = s.thumb(&item.id).expect("thumb");
        assert!(thumb.starts_with(&[0xff, 0xd8]), "thumbnail is a JPEG");
        let dir = std::env::temp_dir().join(format!("declutter-phone-live-{}", std::process::id()));
        let (path, sha) = s.download(&item, &dir, &AtomicBool::new(false), |_| {}).expect("download");
        assert_eq!(std::fs::metadata(&path).unwrap().len(), item.size);
        println!("downloaded {} ({} bytes) sha256 {}", path.display(), item.size, &sha[..16]);
        assert!(s.trash(&item.id, &"0".repeat(64)).is_err(), "a wrong fingerprint must be refused");
        if std::env::var("DECLUTTER_PHONE_MOVE").as_deref() == Ok("1") {
            let freed = s.trash(&item.id, &sha).expect("trash");
            println!("moved to the phone's trash, {freed} bytes");
        }
        // Without the token nothing is readable.
        let (bare, _) = agent(Expect::Known(vec![hex32(&known.fingerprint).unwrap()])).unwrap();
        let err = bare.get(&format!("{}/media", s.base)).call().unwrap_err();
        assert!(matches!(err, ureq::Error::Status(401, _)), "no token, no access");
        // A wrong pairing code must fail the TLS check.
        let wrong = connect(&addr, Some("00000-00000"), &[], "x", |_| {}).err().unwrap();
        println!("wrong code: {wrong}");
        assert!(wrong.contains("different phone"));
        std::fs::remove_dir_all(dir).unwrap();
    }
}
