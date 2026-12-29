//! The few functions of ONNX Runtime a voice needs. The library itself comes with the app (onnxruntime-android).
#![allow(non_snake_case)]
use crate::library::Library;
use std::ffi::{c_char, c_void};

macro_rules! things { ($($t:ident)*) => { $(#[repr(C)] pub struct $t { _own: [u8; 0] })* } }
things! { Status Env Session SessionOptions RunOptions MemoryInfo Allocator Value TypeAndShape }

/// Path letters of a file: UTF-16 on Windows (only for the tests on a computer).
#[cfg(windows)]
pub type PathChar = u16;
#[cfg(not(windows))]
pub type PathChar = c_char;

pub const WARNING: i32 = 2;
pub const ARENA: i32 = 1;
pub const DEFAULT_MEMORY: i32 = 0;
pub const FLOAT: i32 = 1;
pub const INT64: i32 = 7;

/// ONNX Runtime gives one long list of functions. The number is a function's place in it (struct OrtApi in
/// onnxruntime_c_api.h); new versions only add to the end, so a place never changes.
macro_rules! api { ($($place:literal $name:ident($($t:ty),*) $(-> $r:ty)?;)*) => {
    pub struct Api { $(pub $name: unsafe extern "system" fn($($t),*) $(-> $r)?,)* }
    impl Api { unsafe fn read(list: *const *const c_void) -> Api { Api { $($name: std::mem::transmute(*list.add($place)),)* } } }
} }
type Out<T> = *mut *mut T;
type Text = *const c_char;
api! {
    2 GetErrorMessage(*const Status) -> Text;
    3 CreateEnv(i32, Text, Out<Env>) -> *mut Status;
    6 DisableTelemetryEvents(*const Env) -> *mut Status;
    7 CreateSession(*const Env, *const PathChar, *const SessionOptions, Out<Session>) -> *mut Status;
    9 Run(*mut Session, *const RunOptions, *const Text, *const *const Value, usize, *const Text, usize, Out<Value>) -> *mut Status;
    10 CreateSessionOptions(Out<SessionOptions>) -> *mut Status;
    24 SetIntraOpNumThreads(*mut SessionOptions, i32) -> *mut Status;
    25 SetInterOpNumThreads(*mut SessionOptions, i32) -> *mut Status;
    30 SessionGetInputCount(*const Session, *mut usize) -> *mut Status;
    36 SessionGetInputName(*const Session, usize, *mut Allocator, Out<c_char>) -> *mut Status;
    37 SessionGetOutputName(*const Session, usize, *mut Allocator, Out<c_char>) -> *mut Status;
    39 CreateRunOptions(Out<RunOptions>) -> *mut Status;
    46 RunOptionsSetTerminate(*mut RunOptions) -> *mut Status;
    49 CreateTensorWithDataAsOrtValue(*const MemoryInfo, *mut c_void, usize, *const i64, usize, i32, Out<Value>) -> *mut Status;
    51 GetTensorMutableData(*mut Value, Out<c_void>) -> *mut Status;
    60 GetTensorElementType(*const TypeAndShape, *mut i32) -> *mut Status;
    64 GetTensorShapeElementCount(*const TypeAndShape, *mut usize) -> *mut Status;
    65 GetTensorTypeAndShape(*const Value, Out<TypeAndShape>) -> *mut Status;
    69 CreateCpuMemoryInfo(i32, i32, Out<MemoryInfo>) -> *mut Status;
    76 AllocatorFree(*mut Allocator, *mut c_void) -> *mut Status;
    78 GetAllocatorWithDefaultOptions(Out<Allocator>) -> *mut Status;
    93 ReleaseStatus(*mut Status);
    95 ReleaseSession(*mut Session);
    96 ReleaseValue(*mut Value);
    97 ReleaseRunOptions(*mut RunOptions);
    99 ReleaseTensorTypeAndShapeInfo(*mut TypeAndShape);
    100 ReleaseSessionOptions(*mut SessionOptions);
    130 AddSessionConfigEntry(*mut SessionOptions, Text, Text) -> *mut Status;
}

/// All of the functions above are older than this version.
const VERSION: u32 = 17;
#[repr(C)]
struct Base { GetApi: unsafe extern "system" fn(u32) -> *const *const c_void, GetVersionString: unsafe extern "system" fn() -> Text }

pub fn open(path: &str) -> Result<Api, String> {
    unsafe {
        let base = Library::open(path)?.find::<unsafe extern "system" fn() -> *const Base>("OrtGetApiBase")?();
        let list = ((*base).GetApi)(VERSION);
        if list.is_null() { Err("another version of ONNX Runtime".into()) } else { Ok(Api::read(list)) }
    }
}
