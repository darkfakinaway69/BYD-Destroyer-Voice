//! Between Kotlin (Core.kt) and the rest. Nothing in here decides anything. A file that can't be used becomes a BadVoice in
//! Kotlin, any other problem (also a bug in Rust) an IllegalStateException: never a crash of the whole app.
#![allow(non_snake_case, clippy::missing_safety_doc)]
use crate::{config::Config, engine, engine::{Say, Style}, files, library::Library, model, model::{lock, Stopper}, sound, Fault, Res};
use jni_sys::*;
use std::ffi::CStr;
use std::panic::{catch_unwind, AssertUnwindSafe};
use std::path::{Path, PathBuf};
use std::ptr::null_mut;
use std::sync::{Arc, Mutex, OnceLock};

macro_rules! jni { ($env:expr, $f:ident $(, $a:expr)*) => { ((**$env).$f.expect("JNI"))($env $(, $a)*) } }

struct Env(*mut JNIEnv);
impl Env {
    fn str(&self, s: jstring) -> String {
        if s.is_null() { return String::new() }
        unsafe {
            let mut v = vec![0u16; jni!(self.0, GetStringLength, s) as usize];
            jni!(self.0, GetStringRegion, s, 0, v.len() as jsize, v.as_mut_ptr());
            String::from_utf16_lossy(&v)
        }
    }
    fn path(&self, s: jstring) -> PathBuf { self.str(s).into() }
    fn new_str(&self, s: &str) -> jstring {
        let u: Vec<u16> = s.encode_utf16().collect();
        unsafe { jni!(self.0, NewString, u.as_ptr(), u.len() as jsize) }
    }
    fn strings(&self, a: jobjectArray) -> Vec<String> {
        unsafe {
            (0..jni!(self.0, GetArrayLength, a)).map(|i| {
                let s = jni!(self.0, GetObjectArrayElement, a, i);
                let r = self.str(s);
                jni!(self.0, DeleteLocalRef, s);
                r
            }).collect()
        }
    }
    fn new_strings(&self, v: &[String]) -> jobjectArray {
        unsafe {
            let class = jni!(self.0, FindClass, c"java/lang/String".as_ptr());
            let a = jni!(self.0, NewObjectArray, v.len() as jsize, class, null_mut());
            if a.is_null() { return a }
            for (i, s) in v.iter().enumerate() {
                let s = self.new_str(s);
                jni!(self.0, SetObjectArrayElement, a, i as jsize, s);
                jni!(self.0, DeleteLocalRef, s);
            }
            a
        }
    }
    fn floats(&self, a: jfloatArray, from: jint, n: jint) -> Vec<f32> {
        unsafe {
            let all = jni!(self.0, GetArrayLength, a);
            let from = from.clamp(0, all);
            let mut v = vec![0f32; n.clamp(0, all - from) as usize];
            jni!(self.0, GetFloatArrayRegion, a, from, v.len() as jsize, v.as_mut_ptr());
            v
        }
    }
    fn waiting(&self) -> bool { unsafe { jni!(self.0, ExceptionCheck) != JNI_FALSE } }
    fn throw(&self, class: &CStr, message: &str) {
        unsafe {
            if self.waiting() { return }
            let c = jni!(self.0, FindClass, class.as_ptr());
            if c.is_null() { return }
            let make = jni!(self.0, GetMethodID, c, c"<init>".as_ptr(), c"(Ljava/lang/String;)V".as_ptr());
            if make.is_null() { return }
            let e = jni!(self.0, NewObjectA, c, make, &jvalue { l: self.new_str(message) });
            if !e.is_null() { jni!(self.0, Throw, e); }
        }
    }
}

fn run<T>(env: *mut JNIEnv, nothing: T, f: impl FnOnce(&Env) -> Res<T>) -> T {
    let e = Env(env);
    match catch_unwind(AssertUnwindSafe(|| f(&e))) {
        Ok(Ok(v)) => v,
        Ok(Err(Fault::Voice(m))) => { e.throw(c"com/gil/byd/destroyer/voice/BadVoice", &m); nothing }
        Ok(Err(Fault::Other(m))) => { e.throw(c"java/lang/IllegalStateException", &m); nothing }
        Err(_) => { e.throw(c"java/lang/IllegalStateException", "The voice couldn't speak."); nothing }
    }
}

// ---- espeak-ng ----

/// k2-fsa's ready-made pronunciation library is written to be called from Java, so its functions want Java's own things.
struct Sounds {
    start: unsafe extern "system" fn(*mut JNIEnv, jclass, jstring) -> jint,
    text: unsafe extern "system" fn(*mut JNIEnv, jclass, jstring, jstring) -> jlong,
    count: unsafe extern "system" fn(*mut JNIEnv, jclass, jlong) -> jint,
    get: unsafe extern "system" fn(*mut JNIEnv, jclass, jlong, jint) -> jintArray,
    done: unsafe extern "system" fn(*mut JNIEnv, jclass, jlong),
}
static SOUNDS: OnceLock<Result<Sounds, String>> = OnceLock::new();
static STARTED: Mutex<bool> = Mutex::new(false);

fn sounds() -> Res<&'static Sounds> {
    SOUNDS.get_or_init(|| unsafe {
        let lib = Library::open("libpiper-phonemize-jni.so")?;
        macro_rules! find { ($name:literal) => { lib.find(concat!("Java_com_github_csukuangfj_piper_phonemize_PiperPhonemize_native", $name))? } }
        Ok(Sounds { start: find!("Initialize"), text: find!("Text"), count: find!("GetNumSentences"), get: find!("GetPhonemes"), done: find!("DestroyResult") })
    }).as_ref().map_err(|e| Fault::Other(format!("The pronunciation didn't open: {e}")))
}

impl Env {
    /// `data`: the folder with espeak-ng's own files.
    fn pronounce(&self, data: jstring, text: &str, accent: &str) -> Res<Vec<Vec<i32>>> {
        let s = sounds()?;
        let failed = |what: &str| Err(Fault::Other(format!("espeak-ng didn't {what}")));
        unsafe {
            let mut started = lock(&STARTED);
            if !*started {
                if (s.start)(self.0, null_mut(), data) < 0 || self.waiting() { return failed("start") }
                *started = true;
            }
            let (t, a) = (self.new_str(text), self.new_str(accent));
            let h = (s.text)(self.0, null_mut(), t, a);
            jni!(self.0, DeleteLocalRef, t);
            jni!(self.0, DeleteLocalRef, a);
            if self.waiting() { return failed("answer") }
            if h == 0 { return Ok(Vec::new()) }
            let mut all = Vec::new();
            for i in 0..(s.count)(self.0, null_mut(), h) {
                let a = (s.get)(self.0, null_mut(), h, i);
                if a.is_null() || self.waiting() { break }
                let mut v = vec![0; jni!(self.0, GetArrayLength, a) as usize];
                jni!(self.0, GetIntArrayRegion, a, 0, v.len() as jsize, v.as_mut_ptr());
                jni!(self.0, DeleteLocalRef, a);
                all.push(v);
            }
            (s.done)(self.0, null_mut(), h);
            if self.waiting() { return failed("answer") }
            Ok(all)
        }
    }
}

// ---- what Kotlin keeps a number for ----
// Kotlin calls free exactly once and nothing after it (Core.Held).

unsafe fn say<R>(h: jlong, f: impl FnOnce(&mut Say) -> Res<R>) -> Res<R> { f(&mut lock((h as *const Mutex<Say>).as_ref().ok_or(Fault::Other("already closed".into()))?)) }
unsafe fn stopper(h: jlong) -> Res<Arc<Stopper>> { (h as *const Arc<Stopper>).as_ref().cloned().ok_or(Fault::Other("already closed".into())) }

macro_rules! core { ($($name:ident($e:ident $(, $a:ident: $t:ty)*) -> $r:ty, $nothing:expr => $body:expr;)*) => { $(
    #[no_mangle] pub unsafe extern "system" fn $name(env: *mut JNIEnv, _: jclass $(, $a: $t)*) -> $r { run(env, $nothing, |$e: &Env| $body) }
)* } }

const NULL: jobject = null_mut();

core! {
    Java_com_gil_byd_destroyer_voice_Core_library(e, path: jstring, threads: jint) -> (), () => { model::library(e.str(path), threads); Ok(()) };

    // ---- voice files ----
    Java_com_gil_byd_destroyer_voice_Core_config(e, text: jstring) -> jobjectArray, NULL => {
        let c = Config::parse(&e.str(text))?;
        let mut v = vec![c.rate.to_string(), c.accent, if c.letters { "1".into() } else { String::new() }, c.language, c.country];
        v.extend(c.speakers);
        Ok(e.new_strings(&v))
    };
    Java_com_gil_byd_destroyer_voice_Core_find(e, root: jstring) -> jobjectArray, NULL =>
        Ok(e.new_strings(&files::find(&e.path(root)).into_iter().flat_map(|f| [f.model.to_string_lossy().into_owned(), f.settings.map_or(String::new(), |s| s.to_string_lossy().into_owned()), f.place]).collect::<Vec<_>>()));
    Java_com_gil_byd_destroyer_voice_Core_nice(e, file: jstring) -> jstring, NULL => Ok(e.new_str(&files::nice(&e.str(file))));
    Java_com_gil_byd_destroyer_voice_Core_free(e, name: jstring, file: jstring, taken: jobjectArray) -> jstring, NULL => Ok(e.new_str(&files::free(&e.str(name), &e.str(file), &e.strings(taken))));
    Java_com_gil_byd_destroyer_voice_Core_wrong(e, file: jstring) -> jstring, NULL => Ok(e.new_str(&files::wrong(&e.str(file))));
    Java_com_gil_byd_destroyer_voice_Core_tryOut(e, folder: jstring, text: jstring, data: jstring) -> (), () => engine::try_out(&e.path(folder), &e.str(text), &|t, a| e.pronounce(data, t, a));

    // ---- speaking ----
    Java_com_gil_byd_destroyer_voice_Core_prepare(e, id: jstring, folder: jstring, data: jstring) -> (), () => engine::prepare(&e.str(id), Path::new(&e.str(folder)), &|t, a| e.pronounce(data, t, a));
    Java_com_gil_byd_destroyer_voice_Core_forget(e, id: jstring) -> (), () => { engine::forget(&e.str(id)); Ok(()) };
    Java_com_gil_byd_destroyer_voice_Core_freeMemory(_e) -> (), () => { engine::free_memory(); Ok(()) };
    Java_com_gil_byd_destroyer_voice_Core_stopperNew(_e) -> jlong, 0 => Ok(Box::into_raw(Box::new(Arc::new(Stopper::default()))) as jlong);
    Java_com_gil_byd_destroyer_voice_Core_stopperFree(_e, h: jlong) -> (), () => { drop(Box::from_raw(h as *mut Arc<Stopper>)); Ok(()) };
    Java_com_gil_byd_destroyer_voice_Core_stopperStop(_e, h: jlong) -> (), () => { stopper(h)?.stop(); Ok(()) };
    Java_com_gil_byd_destroyer_voice_Core_sayNew(e, id: jstring, folder: jstring, text: jstring, speaker: jint, fast: jfloat, high: jfloat, mood: jfloat, even: jboolean, stop: jlong) -> jlong, 0 => {
        let style = Style { speaker: speaker as i64, fast, high, mood, even: even != 0 };
        let s = Say::new(e.str(id), e.path(folder), e.str(text), style, stopper(stop)?)?;
        Ok(Box::into_raw(Box::new(Mutex::new(s))) as jlong)
    };
    Java_com_gil_byd_destroyer_voice_Core_sayFree(_e, h: jlong) -> (), () => { drop(Box::from_raw(h as *mut Mutex<Say>)); Ok(()) };
    Java_com_gil_byd_destroyer_voice_Core_sayRate(_e, h: jlong) -> jint, 0 => say(h, |s| Ok(s.rate() as jint));
    Java_com_gil_byd_destroyer_voice_Core_sayNext(e, h: jlong, data: jstring) -> jfloatArray, NULL => {
        let Some(x) = say(h, |s| s.next(&|t, a| e.pronounce(data, t, a)))? else { return Ok(NULL) };
        let a = jni!(e.0, NewFloatArray, x.len() as jsize);
        if !a.is_null() { jni!(e.0, SetFloatArrayRegion, a, 0, x.len() as jsize, x.as_ptr()) }
        Ok(a)
    };

    // ---- finished sound ----
    Java_com_gil_byd_destroyer_voice_Core_loudness(e, x: jfloatArray, from: jint, n: jint, rate: jint) -> jfloat, 0.0 => Ok(sound::loudness(&e.floats(x, from, n), rate.max(0) as u32));
    Java_com_gil_byd_destroyer_voice_Core_pcm(e, x: jfloatArray) -> jbyteArray, NULL => {
        let b = sound::pcm(&e.floats(x, 0, jint::MAX));
        let a = jni!(e.0, NewByteArray, b.len() as jsize);
        if !a.is_null() { jni!(e.0, SetByteArrayRegion, a, 0, b.len() as jsize, b.as_ptr() as *const jbyte) }
        Ok(a)
    };
}
