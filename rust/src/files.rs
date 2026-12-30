//! Voice files on the head unit and their names.
use std::fs;
use std::path::{Path, PathBuf};

pub struct Found { pub model: PathBuf, pub settings: Option<PathBuf>, pub place: String }

const DEEPEST: usize = 5;
const MOST: usize = 60;

/// Every .onnx in Download and other folders, with (or missing) its .onnx.json.
pub fn find(root: &Path) -> Vec<Found> {
    let mut out = Vec::new();
    walk(root, root, 1, &mut out);
    out
}

fn walk(root: &Path, dir: &Path, depth: usize, out: &mut Vec<Found>) {
    let Ok(all) = fs::read_dir(dir) else { return };
    let mut all: Vec<PathBuf> = all.flatten().map(|e| e.path()).collect();
    all.sort();
    for f in all {
        if out.len() >= MOST { return }
        let Ok(about) = fs::metadata(&f) else { continue };
        let name = name_of(&f);
        if about.is_dir() {
            if depth < DEEPEST && !name.starts_with('.') && !(name == "Android" && dir == root) { walk(root, &f, depth + 1, out) }
        } else if about.is_file() && about.len() > 1_000_000 && ends(&name, ".onnx") {
            let place = if dir == root { "Internal storage".into() } else { name_of(dir) };
            out.push(Found { settings: settings_of(&f, dir), model: f, place });
        }
    }
}

fn name_of(f: &Path) -> String { f.file_name().unwrap_or_default().to_string_lossy().into_owned() }
fn ends(name: &str, end: &str) -> bool { name.to_lowercase().ends_with(end) }

fn settings_of(model: &Path, dir: &Path) -> Option<PathBuf> {
    let near: Vec<PathBuf> = fs::read_dir(dir).ok()?.flatten().map(|e| e.path())
        .filter(|f| ends(&name_of(f), ".json") && fs::metadata(f).is_ok_and(|m| m.is_file() && (200..=2_000_000).contains(&m.len()))).collect();
    let stem = |f: &Path| f.file_stem().unwrap_or_default().to_string_lossy().to_lowercase();
    let own = format!("{}.json", name_of(model)).to_lowercase();
    near.iter().find(|f| name_of(f).to_lowercase() == own).or_else(|| near.iter().find(|f| stem(f) == stem(model)))
        .or_else(|| match &near[..] { [one] if fs::read_to_string(one).is_ok_and(|t| t.contains("phoneme_id_map")) => Some(one), _ => None }).cloned()
}

/// Why a picked file isn't a voice.
pub fn wrong(name: &str) -> String {
    let end = name.rsplit_once('.').map_or("", |(_, e)| e);
    match end.to_lowercase().as_str() {
        "pth" | "pt" | "ckpt" | "safetensors" => format!("This is a voice for making voices on a computer (.{end}). Look for a Piper version: an .onnx file."),
        "nemo" | "riva" => "NVIDIA voices don't work here. Look for a Piper version: an .onnx file.".into(),
        "zip" | "gz" | "bz2" | "7z" | "rar" => "Unpack this file first, then pick the .onnx file and the .onnx.json file inside.".into(),
        _ => "Pick a Piper voice: the .onnx file and its .onnx.json file.".into(),
    }
}

/// "glados_piper_medium.onnx" → "GLaDOS"; "en_US-amy-medium.onnx" → "Amy". The person can change it.
pub fn nice(file: &str) -> String {
    let file = file.strip_suffix(".onnx").or_else(|| file.strip_suffix(".ONNX")).unwrap_or(file);
    let words: Vec<String> = without_locale(file).split(['_', '-', ' ', '.'])
        .filter(|w| !w.trim().is_empty() && !["piper", "medium", "low", "high", "vits", "model", "voice", "x", "onnx", "en", "us"].contains(&w.to_lowercase().as_str())).map(capital).collect();
    match words.join(" ").as_str() { "" => "My voice".into(), "Glados" => "GLaDOS".into(), "Jarvis" => "JARVIS".into(), n => n.into() }
}

fn without_locale(name: &str) -> &str {
    let b = name.as_bytes();
    let n = b.iter().take_while(|c| c.is_ascii_lowercase()).count();
    let line = |i: usize| matches!(b.get(i), Some(b'_' | b'-'));
    let big = |i: usize| b.get(i).is_some_and(u8::is_ascii_uppercase);
    if (2..=3).contains(&n) && line(n) && big(n + 1) && big(n + 2) && line(n + 3) { &name[n + 4..] } else { name }
}

fn capital(w: &str) -> String {
    let mut c = w.chars();
    c.next().map_or(String::new(), |f| f.to_uppercase().chain(c).collect())
}

/// A name no other voice has: "GLaDOS", then "GLaDOS High" (the file's quality), then "GLaDOS 2".
pub fn free(name: &str, file: &str, taken: &[String]) -> String {
    let ok = |n: &String| !taken.iter().any(|t| t.to_lowercase() == n.to_lowercase());
    let more = quality(file).map(|q| format!("{name} {q}"));
    std::iter::once(name.to_string()).chain(more).chain((2..).map(|i| format!("{name} {i}"))).find(ok).unwrap_or_default()
}

fn quality(file: &str) -> Option<String> {
    let low = file.to_ascii_lowercase();
    let b = low.as_bytes();
    let letter = |i: Option<usize>| i.and_then(|i| b.get(i)).is_some_and(u8::is_ascii_lowercase);
    (0..b.len()).find_map(|i| ["x_low", "low", "medium", "high"].into_iter()
        .find(|q| b[i..].starts_with(q.as_bytes()) && !letter(i.checked_sub(1)) && !letter(Some(i + q.len()))))
        .map(|q| capital(&q.replace('_', "-")))
}

#[cfg(test)]
mod tests {
    use super::*;

    #[test] fn every_voice_has_its_own_name() {
        let f = |n: &str, file: &str, t: &[&str]| free(n, file, &t.iter().map(|s| s.to_string()).collect::<Vec<_>>());
        assert_eq!("GLaDOS", f("GLaDOS", "en_US-glados-high.onnx", &["Amy"]));
        assert_eq!("GLaDOS High", f("GLaDOS", "en_US-glados-high.onnx", &["GLaDOS"]));
        assert_eq!("GLaDOS 2", f("GLaDOS", "en_US-glados-high.onnx", &["GLaDOS", "glados high"]));
        assert_eq!("My voice 2", f("My voice", "x.onnx", &["My voice"]));
        assert_eq!("Amy X-low", f("Amy", "en_US-amy-x_low.onnx", &["Amy"]));
        assert_eq!("Amy 2", f("Amy", "yellowhigher.onnx", &["Amy"]));
    }

    #[test] fn names_of_files() {
        for (file, name) in [("glados_piper_medium.onnx", "GLaDOS"), ("en_GB-jarvis-high.onnx", "JARVIS"), ("en_US-amy-medium.onnx", "Amy"), ("de_DE-thorsten_emotional-medium.onnx", "Thorsten Emotional"), ("model.onnx", "My voice"), ("ünal.onnx", "Ünal")] { assert_eq!(name, nice(file)) }
        assert!(wrong("a.PTH").contains("(.PTH)") && wrong("a.zip").contains("Unpack") && wrong("a").contains("Pick a Piper voice"));
    }
}
