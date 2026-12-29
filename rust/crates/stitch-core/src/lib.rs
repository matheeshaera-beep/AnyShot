//! High-speed horizontal & vertical scrolling screenshot stitching engine.

pub mod blender;
pub mod encoder;
pub mod frame;
pub mod matcher;
pub mod session;
mod translation;


pub use frame::{CropInsets, RgbImage};
pub use matcher::{Direction, MatchOutcome};
pub use session::{FinishResult, PushReport, PushStatus, StitchSession};
mod spool;
pub use spool::crop_draft;
