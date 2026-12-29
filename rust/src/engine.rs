//! Text → sound, sentence by sentence, with the voice kept in memory (two when two apps use different ones).
use crate::{bad, config::Config, model::{lock, scales, Model, Stopper}, sound, text, Fault, Res};
use std::path::{Path, PathBuf};
use std::sync::{Arc, Mutex, TryLockError};

/// Turns a text into the sounds of an accent, sentence by sentence (espeak-ng). One text at a time: the library isn't made for more.
pub type Pronounce<'a> = &'a dyn Fn(&str, &str) -> Res<Vec<Vec<i32>>>;

/// Seconds of quiet between two sentences.
const PAUSE: f32 = 0.22;
const KEEP_SECONDS: usize = 5;
const KEPT: usize = 24;

/// How the voice speaks: the person's own settings together with what the other app asks for.
#[derive(Clone, Copy, PartialEq)]
pub struct Style { pub speaker: i64, pub fast: f32, pub high: f32, pub mood: f32, pub even: bool }

#[derive(Clone, PartialEq)]
struct Key { voice: String, style: Style, sounds: Vec<i32> }

struct Engine {
    /// The one used last is at the end.
    loaded: Vec<(String, Model)>,
    /// The last short sentences, ready to be heard again at once ("Turn right."): at most about 10 MB.
    again: Vec<(Key, Vec<f32>)>,
}
/// Held only while a sentence is made, never while it is heard: another app's direction can be made in between.
static ENGINE: Mutex<Engine> = Mutex::new(Engine { loaded: Vec::new(), again: Vec::new() });

impl Engine {
    fn load(&mut self, id: &str, folder: &Path) -> Res<&mut Model> {
        if let Some(i) = self.loaded.iter().position(|l| l.0 == id) { let l = self.loaded.remove(i); self.loaded.push(l) }
        else {
            if self.loaded.len() > 1 { self.loaded.remove(0); }
            self.loaded.push((id.into(), Model::open(&folder.join("voice.onnx"))?));
        }
        Ok(&mut self.loaded.last_mut().ok_or(Fault::Other("no voice".into()))?.1)
    }
    fn heard(&mut self, key: &Key) -> Option<Vec<f32>> {
        let i = self.again.iter().position(|a| a.0 == *key)?;
        let a = self.again.remove(i);
        self.again.push(a);
        self.again.last().map(|a| a.1.clone())
    }
    fn keep(&mut self, key: Key, x: Vec<f32>) {
        self.again.retain(|a| a.0 != key);
        if self.again.len() >= KEPT { self.again.remove(0); }
        self.again.push((key, x));
    }
}

fn config(folder: &Path) -> Res<Config> { Config::parse(&std::fs::read_to_string(folder.join("voice.json")).map_err(|e| Fault::Other(format!("The voice's files can't be read: {e}")))?) }

fn sentences(words: &str, c: &Config, pronounce: Pronounce) -> Res<Vec<Vec<i32>>> {
    let clean = text::tidy(words);
    if !text::anything_to_say(&clean) { return Ok(Vec::new()) }
    if c.letters { return Ok(text::cut(&text::letters(&clean, &c.language))) }
    Ok(pronounce(&clean, &c.accent)?.iter().flat_map(|s| text::cut(s)).collect())
}

/// One text being said.
pub struct Say { id: String, folder: PathBuf, config: Config, words: Option<String>, sentences: Vec<Vec<i32>>, at: usize, style: Style, stop: Arc<Stopper> }

impl Say {
    /// Quick: all the work, and the waiting for another app's sentence, is in `next`.
    pub fn new(id: String, folder: PathBuf, words: String, style: Style, stop: Arc<Stopper>) -> Res<Say> {
        let config = config(&folder)?;
        let style = Style { fast: style.fast.clamp(0.4, 3.0), high: style.high.clamp(0.5, 2.0), ..style };
        Ok(Say { id, folder, config, words: Some(words), sentences: Vec::new(), at: 0, style, stop })
    }
    pub fn rate(&self) -> u32 { self.config.rate }

    /// The next finished piece; None at the end, or when stopped.
    pub fn next(&mut self, pronounce: Pronounce) -> Res<Option<Vec<f32>>> {
        if let Some(words) = self.words.take() {
            let _one = lock(&ENGINE);
            if self.stop.stopped() { return Ok(None) }
            self.sentences = sentences(&words, &self.config, pronounce)?;
        }
        while self.at < self.sentences.len() {
            let last = self.at + 1 == self.sentences.len();
            let key = Key { voice: self.id.clone(), style: self.style, sounds: std::mem::take(&mut self.sentences[self.at]) };
            self.at += 1;
            let Some(mut x) = self.sentence(key)? else { return Ok(None) };
            if x.is_empty() { continue }
            if !last { x.resize(x.len() + (PAUSE * self.rate() as f32 / self.style.fast) as usize, 0.0) }
            return Ok(Some(x));
        }
        Ok(None)
    }

    fn sentence(&self, key: Key) -> Res<Option<Vec<f32>>> {
        let (s, rate) = (self.style, self.rate());
        let made = {
            let mut e = lock(&ENGINE);
            if self.stop.stopped() { return Ok(None) }
            if let Some(x) = e.heard(&key) { return Ok(Some(x)) }
            e.load(&self.id, &self.folder)?.make(&self.config.numbers(&key.sounds), s.speaker, scales(&self.config, s.mood, s.high / s.fast), &self.stop)?
        };
        let Some(made) = made else { return Ok(None) };
        let mut x = sound::trim(sound::faster(made, s.high), rate);
        if s.even { sound::even(&mut x, rate) }
        if x.len() < KEEP_SECONDS * rate as usize { lock(&ENGINE).keep(key, x.clone()) }
        Ok(Some(x))
    }
}

/// Opens the voice ahead of time, so the first sentence doesn't wait for it.
pub fn prepare(id: &str, folder: &Path, pronounce: Pronounce) -> Res<()> {
    let c = config(folder)?;
    let mut e = lock(&ENGINE);
    e.load(id, folder)?;
    sentences("Ready", &c, pronounce).map(|_| ())
}

/// Closes a voice (removed, or no longer picked).
pub fn forget(id: &str) { let mut e = lock(&ENGINE); e.loaded.retain(|l| l.0 != id); e.again.clear() }

/// Android is short of memory: closes all voices, unless one is speaking right now.
pub fn free_memory() {
    let mut e = match ENGINE.try_lock() { Ok(e) => e, Err(TryLockError::Poisoned(e)) => e.into_inner(), Err(TryLockError::WouldBlock) => return };
    e.loaded.clear();
    e.again = Vec::new();
}

/// Tries a new voice before it counts: it has to open and be heard.
pub fn try_out(folder: &Path, words: &str, pronounce: Pronounce) -> Res<()> {
    let c = config(folder)?;
    let mut model = Model::open(&folder.join("voice.onnx"))?;
    let all = { let _one = lock(&ENGINE); sentences(words, &c, pronounce)? };
    let Some(first) = all.first() else { return bad(format!("This voice's language (\"{}\") isn't known to the app.", c.accent)) };
    let x = model.make(&c.numbers(first), 0, scales(&c, 1.0, 1.0), &Stopper::default())?.unwrap_or_default();
    if x.len() < c.rate as usize / 5 || sound::loudness(&x, c.rate) < 0.002 { return bad("The voice opened but stayed silent.") }
    Ok(())
}

#[cfg(test)]
mod tests {
    use super::*;

    #[test] fn sentences_for_each_kind_of_voice() {
        let json = crate::config::tests::json;
        let say = |w: &str, extra: &str| sentences(w, &Config::parse(&json(extra, "de")).unwrap(), &|t, a| { assert_eq!("de", a); Ok(vec![t.chars().map(|c| c as i32).collect(), vec![]]) }).unwrap();
        assert_eq!(vec!["Ab.".chars().map(|c| c as i32).collect::<Vec<_>>()], say("**Ab**", ""));
        assert_eq!(vec!["ab.".chars().map(|c| c as i32).collect::<Vec<_>>()], say("Ab", r#""phoneme_type":"text","#));
        assert!(say(" … ", "").is_empty());
    }

    #[test] fn short_sentences_are_kept_and_the_oldest_goes_first() {
        let key = |i: i32| Key { voice: "a".into(), style: Style { speaker: 0, fast: 1.0, high: 1.0, mood: 1.0, even: true }, sounds: vec![i] };
        let mut e = Engine { loaded: vec![], again: vec![] };
        for i in 0..KEPT as i32 { e.keep(key(i), vec![i as f32]) }
        assert_eq!(Some(vec![0.0]), e.heard(&key(0)));
        e.keep(key(99), vec![9.0]);
        assert!(e.heard(&key(1)).is_none() && e.heard(&key(0)).is_some() && e.again.len() == KEPT);
        assert!(e.heard(&Key { style: Style { even: false, ..key(0).style }, ..key(0) }).is_none());
    }

    #[test] fn a_stopped_text_says_nothing() {
        let dir = std::env::temp_dir().join(format!("voice-core-{}", std::process::id()));
        std::fs::create_dir_all(&dir).unwrap();
        std::fs::write(dir.join("voice.json"), crate::config::tests::json("", "en-us")).unwrap();
        let stop = Arc::new(Stopper::default());
        stop.stop();
        let style = Style { speaker: 0, fast: 9.0, high: 0.1, mood: 1.0, even: true };
        let mut s = Say::new("a".into(), dir.clone(), "Hello".into(), style, stop).unwrap();
        assert!(s.style.fast == 3.0 && s.style.high == 0.5 && s.next(&|_, _| panic!("not asked")).unwrap().is_none());
        std::fs::remove_dir_all(dir).unwrap();
    }
}
