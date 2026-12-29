//! One Piper voice (VITS, .onnx) in memory, run by ONNX Runtime.
use crate::{bad, config::Config, ort, ort::{Allocator, Api, Env, MemoryInfo, PathChar, RunOptions, Session, Status, Value}, Fault, Res};
use std::ffi::{c_char, c_void, CStr, CString};
use std::path::Path;
use std::ptr::null_mut;
use std::sync::atomic::{AtomicBool, Ordering};
use std::sync::{Mutex, MutexGuard, OnceLock};

pub fn lock<T>(m: &Mutex<T>) -> MutexGuard<'_, T> { m.lock().unwrap_or_else(|e| e.into_inner()) }

/// ONNX Runtime itself: opened once, for as long as the app runs.
struct Runtime { api: Api, env: *mut Env, memory: *mut MemoryInfo, names: *mut Allocator, threads: i32 }
unsafe impl Send for Runtime {}
unsafe impl Sync for Runtime {}
static RUNTIME: OnceLock<Result<Runtime, String>> = OnceLock::new();
static WHERE: OnceLock<(String, i32)> = OnceLock::new();

/// Says where ONNX Runtime is and how many threads a voice may use. Nothing is opened yet.
pub fn library(path: String, threads: i32) { let _ = WHERE.set((path, threads)); }

fn runtime() -> Res<&'static Runtime> {
    RUNTIME.get_or_init(|| unsafe {
        let (path, threads) = WHERE.get().ok_or("no library")?;
        // Its telemetry to Microsoft is on by default: off before it opens, and once more below.
        std::env::set_var("ORT_DISABLE_TELEMETRY", "1");
        let api = ort::open(path)?;
        let (mut env, mut memory, mut names) = (null_mut(), null_mut(), null_mut());
        let ok = |s| status(&api, s);
        ok((api.CreateEnv)(ort::WARNING, c"voice".as_ptr(), &mut env))?;
        ok((api.DisableTelemetryEvents)(env))?;
        ok((api.CreateCpuMemoryInfo)(ort::ARENA, ort::DEFAULT_MEMORY, &mut memory))?;
        ok((api.GetAllocatorWithDefaultOptions)(&mut names))?;
        Ok(Runtime { api, env, memory, names, threads: *threads })
    }).as_ref().map_err(|e| Fault::Other(format!("ONNX Runtime didn't start: {e}")))
}

unsafe fn status(api: &Api, s: *mut Status) -> Result<(), String> {
    if s.is_null() { return Ok(()) }
    let why = CStr::from_ptr((api.GetErrorMessage)(s)).to_string_lossy().into_owned();
    (api.ReleaseStatus)(s);
    Err(why)
}
impl Runtime {
    fn ok(&self, s: *mut Status) -> Res<()> { unsafe { status(&self.api, s) }.map_err(Fault::Other) }
}

/// Something of ONNX Runtime's that has to be given back.
struct Own<T>(*mut T, unsafe extern "system" fn(*mut T));
impl<T> Drop for Own<T> { fn drop(&mut self) { if !self.0.is_null() { unsafe { (self.1)(self.0) } } } }

/// Stops a voice at once, also in the middle of making a sentence (Maps cancels a direction that is no longer right).
#[derive(Default)]
pub struct Stopper { stopped: AtomicBool, running: Mutex<Option<Running>> }
struct Running(*mut RunOptions, &'static Api);
unsafe impl Send for Running {}
impl Running { fn end(&self) { unsafe { let _ = status(self.1, (self.1.RunOptionsSetTerminate)(self.0)); } } }

impl Stopper {
    pub fn stopped(&self) -> bool { self.stopped.load(Ordering::SeqCst) }
    pub fn stop(&self) {
        let running = lock(&self.running);
        self.stopped.store(true, Ordering::SeqCst);
        if let Some(r) = &*running { r.end() }
    }
    fn begin(&self, r: Running) {
        let mut running = lock(&self.running);
        if self.stopped() { r.end() }
        *running = Some(r);
    }
    fn end(&self) { *lock(&self.running) = None }
}

pub struct Model { rt: &'static Runtime, session: Own<Session>, output: CString, speakers: bool }
unsafe impl Send for Model {}

/// How a sentence is said: the model's three dials.
#[derive(Clone, Copy)]
pub struct Scales { pub noise: f32, pub length: f32, pub noise_w: f32 }

impl Model {
    pub fn open(file: &Path) -> Res<Model> {
        let rt = runtime()?;
        unsafe {
            let mut o = null_mut();
            rt.ok((rt.api.CreateSessionOptions)(&mut o))?;
            let o = Own(o, rt.api.ReleaseSessionOptions);
            rt.ok((rt.api.SetIntraOpNumThreads)(o.0, rt.threads))?;
            rt.ok((rt.api.SetInterOpNumThreads)(o.0, 1))?;
            // KleidiAI gives wrong results on arm64 (LiveKit's report, see the Assistant).
            for (k, v) in [(c"mlas.disable_kleidiai", c"1"), (c"session.set_denormal_as_zero", c"1")] { rt.ok((rt.api.AddSessionConfigEntry)(o.0, k.as_ptr(), v.as_ptr()))? }
            #[cfg(windows)]
            let path: Vec<u16> = std::os::windows::ffi::OsStrExt::encode_wide(file.as_os_str()).chain([0]).collect();
            #[cfg(not(windows))]
            let path = CString::new(std::os::unix::ffi::OsStrExt::as_bytes(file.as_os_str())).map_err(|e| Fault::Other(e.to_string()))?;
            let mut session = null_mut();
            if rt.ok((rt.api.CreateSession)(rt.env, path.as_ptr() as *const PathChar, o.0, &mut session)).is_err() { return bad("The voice file can't be opened. It may be damaged or only partly downloaded.") }
            let session = Own(session, rt.api.ReleaseSession);

            let mut n = 0;
            rt.ok((rt.api.SessionGetInputCount)(session.0, &mut n))?;
            let inputs = (0..n).map(|i| name(rt, |a, out| (rt.api.SessionGetInputName)(session.0, i, a, out))).collect::<Res<Vec<_>>>()?;
            let has = |x: &CStr| inputs.iter().any(|i| i.as_c_str() == x);
            if ![c"input", c"input_lengths", c"scales"].into_iter().all(has) { return bad("This .onnx file isn't a Piper voice.") }
            let output = name(rt, |a, out| (rt.api.SessionGetOutputName)(session.0, 0, a, out))?;
            Ok(Model { rt, speakers: has(c"sid"), session, output })
        }
    }

    /// The sound of one sentence, -1..1; None when stopped.
    pub fn make(&mut self, numbers: &[i64], speaker: i64, s: Scales, stop: &Stopper) -> Res<Option<Vec<f32>>> {
        let rt = self.rt;
        let (count, scales, speaker) = ([numbers.len() as i64], [s.noise, s.length, s.noise_w], [speaker]);
        let mut names = vec![c"input", c"input_lengths", c"scales"];
        let mut values = vec![self.whole(numbers, &[1, count[0]])?, self.whole(&count, &[1])?, self.tensor(&scales, &[3], ort::FLOAT)?];
        if self.speakers { names.push(c"sid"); values.push(self.whole(&speaker, &[1])?) }
        let names: Vec<*const c_char> = names.iter().map(|n| n.as_ptr()).collect();
        let inputs: Vec<*const Value> = values.iter().map(|v| v.0 as *const _).collect();
        unsafe {
            let mut how = null_mut();
            rt.ok((rt.api.CreateRunOptions)(&mut how))?;
            let how = Own(how, rt.api.ReleaseRunOptions);
            let mut out = null_mut();
            stop.begin(Running(how.0, &rt.api));
            let done = rt.ok((rt.api.Run)(self.session.0, how.0, names.as_ptr(), inputs.as_ptr(), inputs.len(), &self.output.as_ptr(), 1, &mut out));
            stop.end();
            let out = Own(out, rt.api.ReleaseValue);
            if done.is_err() && stop.stopped() { return Ok(None) }
            done?;

            let mut about = null_mut();
            rt.ok((rt.api.GetTensorTypeAndShape)(out.0, &mut about))?;
            let about = Own(about, rt.api.ReleaseTensorTypeAndShapeInfo);
            let (mut kind, mut n, mut data) = (0, 0, null_mut());
            rt.ok((rt.api.GetTensorElementType)(about.0, &mut kind))?;
            if kind != ort::FLOAT { return bad("This .onnx file isn't a Piper voice.") }
            rt.ok((rt.api.GetTensorShapeElementCount)(about.0, &mut n))?;
            rt.ok((rt.api.GetTensorMutableData)(out.0, &mut data))?;
            Ok(Some(if n == 0 { Vec::new() } else { std::slice::from_raw_parts(data as *const f32, n).to_vec() }))
        }
    }

    fn whole(&self, data: &[i64], shape: &[i64]) -> Res<Own<Value>> { self.tensor(data, shape, ort::INT64) }

    /// Only looks at `data`, which has to outlive it.
    fn tensor<T>(&self, data: &[T], shape: &[i64], kind: i32) -> Res<Own<Value>> {
        let mut v = null_mut();
        unsafe { self.rt.ok((self.rt.api.CreateTensorWithDataAsOrtValue)(self.rt.memory, data.as_ptr() as *mut c_void, std::mem::size_of_val(data), shape.as_ptr(), shape.len(), kind, &mut v))? }
        Ok(Own(v, self.rt.api.ReleaseValue))
    }
}

unsafe fn name(rt: &Runtime, get: impl FnOnce(*mut Allocator, *mut *mut c_char) -> *mut Status) -> Res<CString> {
    let mut p: *mut c_char = null_mut();
    rt.ok(get(rt.names, &mut p))?;
    if p.is_null() { return Err(Fault::Other("a part without a name".into())) }
    let s = CStr::from_ptr(p).to_owned();
    rt.ok((rt.api.AllocatorFree)(rt.names, p as *mut c_void))?;
    Ok(s)
}

pub fn scales(c: &Config, mood: f32, slower: f32) -> Scales { Scales { noise: c.noise * mood, length: c.length * slower, noise_w: c.noise_w * mood } }
