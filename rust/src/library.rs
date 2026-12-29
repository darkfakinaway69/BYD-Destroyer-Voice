//! Opens the app's ready-made libraries. They stay open for as long as the app runs.
use std::ffi::{c_char, c_void, CStr, CString};

pub struct Library(*mut c_void);

#[cfg(unix)]
mod system {
    use super::*;
    extern "C" {
        fn dlopen(name: *const c_char, how: i32) -> *mut c_void;
        fn dlsym(library: *mut c_void, name: *const c_char) -> *mut c_void;
        fn dlerror() -> *const c_char;
    }
    const RTLD_NOW: i32 = if cfg!(target_os = "android") && cfg!(target_pointer_width = "32") { 0 } else { 2 };
    pub unsafe fn open(name: &str) -> *mut c_void { CString::new(name).map_or(std::ptr::null_mut(), |n| dlopen(n.as_ptr(), RTLD_NOW)) }
    pub unsafe fn find(library: *mut c_void, name: &CStr) -> *mut c_void { dlsym(library, name.as_ptr()) }
    pub unsafe fn why() -> String { let e = dlerror(); if e.is_null() { String::new() } else { CStr::from_ptr(e).to_string_lossy().into_owned() } }
}

/// Only for the tests on a computer.
#[cfg(windows)]
mod system {
    use super::*;
    extern "system" {
        fn LoadLibraryW(name: *const u16) -> *mut c_void;
        fn GetProcAddress(library: *mut c_void, name: *const c_char) -> *mut c_void;
    }
    pub unsafe fn open(name: &str) -> *mut c_void { LoadLibraryW(name.encode_utf16().chain([0]).collect::<Vec<_>>().as_ptr()) }
    pub unsafe fn find(library: *mut c_void, name: &CStr) -> *mut c_void { GetProcAddress(library, name.as_ptr()) }
    pub unsafe fn why() -> String { std::io::Error::last_os_error().to_string() }
}

impl Library {
    pub fn open(name: &str) -> Result<Library, String> {
        let l = unsafe { system::open(name) };
        if l.is_null() { Err(format!("{name}: {}", unsafe { system::why() })) } else { Ok(Library(l)) }
    }
    /// # Safety
    /// `F` has to be the type of a function pointer that fits the function called `name`.
    pub unsafe fn find<F: Copy>(&self, name: &str) -> Result<F, String> {
        assert_eq!(std::mem::size_of::<F>(), std::mem::size_of::<*mut c_void>());
        let f = system::find(self.0, &CString::new(name).map_err(|e| e.to_string())?);
        if f.is_null() { Err(format!("{name} is missing")) } else { Ok(std::mem::transmute_copy(&f)) }
    }
}
