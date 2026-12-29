//! The core of BYD Destroyer Voice: everything between a text and its finished sound. The app reaches it only through
//! Core.kt, whose functions are the ones in bridge.rs, name by name. Screens, playback, Android's speech service and the
//! app's files and settings stay in Kotlin.
pub mod config;
pub mod engine;
pub mod files;
pub mod model;
pub mod sound;
pub mod text;

mod bridge;
mod library;
mod ort;

/// What went wrong.
#[derive(Debug, PartialEq)]
pub enum Fault {
    /// A file that can't be used as a voice, in words for the person (BadVoice in Kotlin).
    Voice(String),
    /// Anything else.
    Other(String),
}
pub type Res<T> = Result<T, Fault>;

pub fn bad<T>(why: impl Into<String>) -> Res<T> { Err(Fault::Voice(why.into())) }
